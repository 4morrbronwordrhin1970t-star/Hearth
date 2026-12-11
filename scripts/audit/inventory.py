#!/usr/bin/env python3
"""Reproducible, read-only source coverage inventory; lexical candidates are not resolved calls."""
import argparse, collections, csv, hashlib, json, pathlib, re
p=argparse.ArgumentParser()
p.add_argument('--tree',required=True,type=pathlib.Path)
p.add_argument('--root',action='append',required=True,type=pathlib.Path)
p.add_argument('--out',required=True,type=pathlib.Path)
a=p.parse_args()
data=json.loads(a.tree.read_text())
if data.get('truncated'): raise SystemExit('Incomplete GitHub tree')
a.out.mkdir(parents=True,exist_ok=True)
rows=[]; symbols=[]; controls=[]; imports=[]; references=[]; runtime=[]; tests=[]
counts=collections.Counter()
text_ext={'.kt','.kts','.java','.cpp','.cc','.c','.h','.hpp','.py','.sh','.ps1','.rs','.xml','.json','.toml','.yml','.yaml','.md','.txt','.cmake','.gradle','.bat','.pro','.properties','.js','.ts','.html','.css'}
decl=re.compile(r'\b(?:fun\s+(?:<[^>]+>\s*)?(?:[\w.<>?]+\.)?([A-Za-z_]\w*)\s*\(|(?:class|interface|object|enum\s+class|typealias)\s+([A-Za-z_]\w*)\b|def\s+([A-Za-z_]\w*)\s*\()')
control=re.compile(r'\b(Button|IconButton|TextButton|OutlinedButton|FilledTonalButton|FloatingActionButton|NavigationBarItem|DropdownMenuItem|Switch|Checkbox|RadioButton|Slider|SettingsLink|FeatureAction|clickable|combinedClickable|onClick|onCheckedChange|onValueChange|BackHandler|AlertDialog|ModalBottomSheet)\b')
risk=re.compile(r'\b(?:System\.loadLibrary|external\s+fun|JNIEXPORT|RegisterNatives|startActivity|startService|startForegroundService|finish\(|GlobalScope|runBlocking|!!|catch\s*\(|SharedPreferences|DataStore|rememberSaveable|mutableStateOf|MutableStateFlow|openFileOutput|deleteRecursively|\.delete\(|\.renameTo\(|\.close\(|\.release\()')
def owner(path):
 parts=path.split('/')
 if parts[0]=='app' and 'transiber' in parts:
  tail=parts[parts.index('transiber')+1:]
  return 'app/'+(tail[0] if len(tail)>1 else 'shell')
 return parts[0]
def role(path):
 s=path.lower()
 if '/src/test/' in s or '/src/androidtest/' in s or '/commontest/' in s or '/desktoptest/' in s or '/tests/' in s or '/test/' in s: return 'test'
 if 'third_party' in s or 'third-party' in s or '/vendor/' in s or '/thirdparty/' in s: return 'third-party candidate'
 if '/jniLibs/'.lower() in s or pathlib.Path(s).suffix in {'.so','.aar','.jar','.dll','.dylib','.a'}: return 'binary dependency'
 if s.startswith('docs/') or s.endswith('.md'): return 'documentation'
 if s.startswith('scripts/') or s.startswith('.github/') or 'gradle' in s: return 'build/delivery/tooling'
 if '/res/' in s or '/assets/' in s: return 'resource'
 return 'source/config'
def digest(b): return hashlib.sha1(b'blob '+str(len(b)).encode()+b'\0'+b).hexdigest()
for item in data['tree']:
 if item['type']!='blob':
  if item['type']=='commit': rows.append([item['path'],owner(item['path']),'submodule',item['sha'],'','submodule','',0,'pending','pending','pending','pending'])
  continue
 path=item['path']; mod=owner(path); kind=role(path); b=None; loc=''; mismatch=False
 for root in a.root:
  f=root/path
  if not f.is_file(): continue
  if f.stat().st_size!=item.get('size'): mismatch=True;continue
  raw=f.read_bytes()
  if digest(raw)!=item['sha']: mismatch=True;continue
  b=raw;loc=str(root);break
 status='exact' if b is not None else ('local differs' if mismatch else 'missing')
 counts[status]+=1
 n=0
 if b is not None and (pathlib.Path(path).suffix.lower() in text_ext or pathlib.Path(path).name in {'CMakeLists.txt','gradlew','LICENSE','NOTICE'}):
  try: lines=b.decode('utf-8').splitlines()
  except UnicodeDecodeError: lines=[]
  n=len(lines)
  for i,line in enumerate(lines,1):
   for m in decl.finditer(line):
    name=next(x for x in m.groups() if x)
    symbols.append([path,i,mod,name,line.strip()[:240],'unreviewed'])
   if re.match(r'^\s*(import\s+|#include\s+|from\s+)',line):
    imports.append([path,i,mod,line.strip()[:400]])
   for m in control.finditer(line):
    if kind!='documentation': controls.append([path,i,mod,m.group(),line.strip()[:240],'not run'])
   for m in risk.finditer(line):
    if kind!='documentation': runtime.append([path,i,mod,m.group(),line.strip()[:240],'review required'])
   if re.search(r'\b@Test\b|\bdef test_|\bTEST(?:_F|_P)?\(',line): tests.append([path,i,mod,line.strip()[:240],'not run'])
 rows.append([path,mod,kind,item['sha'],item.get('size'),status,loc,n,'pending','pending','pending','not run'])
def write(name,header,values):
 with (a.out/name).open('w',encoding='utf-8',newline='') as f:
  w=csv.writer(f);w.writerow(header);w.writerows(values)
write('files.csv',['path','owner_candidate','kind_candidate','git_blob_sha1','bytes','availability','verified_root','lines_scanned','responsibility_review','dependency_review','disposition','verification'],rows)
write('symbols.csv',['path','line','owner_candidate','symbol','source','review'],symbols)
write('imports.csv',['path','line','owner_candidate','import_or_include'],imports)
write('ui-candidates.csv',['path','line','owner_candidate','control','source','device_test'],controls)
write('runtime-candidates.csv',['path','line','owner_candidate','operation','source','review'],runtime)
write('test-candidates.csv',['path','line','owner_candidate','source','execution'],tests)
summary={'tree_sha':data.get('sha'),'files':len(rows),'availability':dict(counts),'scanned_text_files':sum(r[7]>0 for r in rows),'symbols':len(symbols),'imports':len(imports),'ui_candidates':len(controls),'runtime_candidates':len(runtime),'test_candidates':len(tests),'reviewed_files':0,'device_passes':0}
(a.out/'summary.json').write_text(json.dumps(summary,indent=2)+'\n')
print(json.dumps(summary,indent=2))
