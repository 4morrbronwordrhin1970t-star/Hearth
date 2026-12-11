#!/usr/bin/env python3
"""Generate the actual architecture from source and JVM class references.

No feature arrow is manually supplied. Source imports and class-file references
are distinct evidence, not guesses about runtime execution. All source-set
variants, including dormant module sources, are listed.
"""
import argparse, collections, html, json, re, struct, zipfile, hashlib, xml.etree.ElementTree as ET
from pathlib import Path

ROOT=Path(__file__).resolve().parents[2]
PKG=re.compile(r'^package\s+([\w.]+)',re.M)
IMP=re.compile(r'^import\s+([\w.]+(?:\.\*)?)(?:\s+as\s+\w+)?',re.M)
DECL=re.compile(r'^(?:(?:public|private|protected|internal|data|sealed|enum|abstract|open|suspend|inline|value|actual|expect|annotation|fun)\s+)*(?:class|object|interface|fun|typealias)\s+(\w+)',re.M)

def invocation_sites(code):
    """Yield (bytecode offset, constant-pool index, opcode) at real instruction boundaries."""
    widths={0x10:2,0x11:3,0x12:2,0x13:3,0x14:3,0x84:3,0xa9:2,
            0xbb:3,0xbc:2,0xbd:3,0xc0:3,0xc1:3,0xc5:4,0xc6:3,0xc7:3,0xc8:5,0xc9:5}
    widths.update({op:2 for op in (*range(0x15,0x1a),*range(0x36,0x3b))})
    widths.update({op:3 for op in (*range(0x99,0xa9),*range(0xb2,0xb9))})
    widths.update({0xb9:5,0xba:5})
    offset=0
    while offset<len(code):
        op=code[offset]
        if op in (0xaa,0xab):
            aligned=(offset+4)&~3
            if op==0xaa:
                _,low,high=struct.unpack_from('>iii',code,aligned)
                count=high-low+1
                if count<0:raise ValueError('Invalid tableswitch')
                end=aligned+12+4*count
            else:
                _,count=struct.unpack_from('>ii',code,aligned)
                if count<0:raise ValueError('Invalid lookupswitch')
                end=aligned+8+8*count
        elif op==0xc4:
            end=offset+(6 if code[offset+1]==0x84 else 4)
        else:
            end=offset+widths.get(op,1)
        if end>len(code):raise ValueError('Truncated bytecode instruction')
        if 0xb6<=op<=0xb9:
            yield offset,struct.unpack_from('>H',code,offset+1)[0],op
        offset=end

def class_info(b):
    # Read the JVM constant pool, then SourceFile attribute. Includes method/field
    # descriptors, superclass/interfaces and synthetic Kotlin coroutine/lambda classes.
    if b[:4]!=b'\xca\xfe\xba\xbe':return None
    off=8
    def take(fmt):
        nonlocal off
        size=struct.calcsize(fmt);v=struct.unpack_from(fmt,b,off);off+=size
        return v[0] if len(v)==1 else v
    n=take('>H');cp=[None]*n;i=1
    while i<n:
        tag=take('>B')
        if tag==1:
            size=take('>H');cp[i]=(tag,b[off:off+size].decode('utf-8','replace'));off+=size
        elif tag in (3,4):off+=4
        elif tag in (5,6):off+=8;i+=1
        elif tag in (7,8,16,19,20):cp[i]=(tag,take('>H'))
        elif tag in (9,10,11,12,17,18):cp[i]=(tag,take('>HH'))
        elif tag==15:off+=3
        else:raise ValueError('Unknown constant pool tag '+str(tag))
        i+=1
    def u(i):
        item=cp[i];return item[1] if item and item[0]==1 else ''
    def c(i):
        item=cp[i];return u(item[1]) if item and item[0]==7 else ''
    flags,this,sup=take('>HHH');name=c(this);interfaces=take('>H');off+=2*interfaces
    def attrs():
        nonlocal off
        result={}
        for _ in range(take('>H')):
            aid=take('>H');size=take('>I');result[u(aid)]=b[off:off+size];off+=size
        return result
    calls=set();native=set()
    for kind in range(2):
        for __ in range(take('>H')):
            access,member_id,descriptor_id=take('>HHH')
            attributes=attrs()
            if kind==1 and access & 0x0100:native.add((u(member_id),u(descriptor_id)))
            if kind==1 and 'Code' in attributes:
                raw=attributes['Code']
                length=struct.unpack_from('>I',raw,4)[0]
                code=raw[8:8+length]
                if len(code)!=length:raise ValueError('Truncated Code')
                for offset,index,op in invocation_sites(code):
                    entry=cp[index]
                    if not entry or entry[0] not in (10,11):raise ValueError('Invalid invoke constant')
                    target,nt=entry[1]
                    pair=cp[nt]
                    if not pair or pair[0]!=12:raise ValueError('Invalid invoke name/type')
                    target_method,target_descriptor=pair[1]
                    calls.add((u(member_id),u(descriptor_id),offset,op,c(target),u(target_method),u(target_descriptor)))
    a=attrs();source=u(struct.unpack('>H',a['SourceFile'])[0]) if 'SourceFile' in a else ''
    refs=set();members=set()
    for item in cp:
        if not item:continue
        if item[0]==7:
            v=u(item[1])
            if v.startswith('['):refs.update(re.findall(r'L([\w/$]+);',v))
            else:refs.add(v)
        elif item[0] in (9,10,11):
            cls,nt=item[1];target=c(cls);pair=cp[nt]
            if pair and pair[0]==12:
                member,descriptor=pair[1];members.add((target,u(member),u(descriptor)))
        elif item[0] in (12,16):
            v=u(item[1][1] if item[0]==12 else item[1]);refs.update(re.findall(r'L([\w/$]+);',v))
    return name,source,refs-{name},members,calls,native

def source_inventory(target="android",source_list=None):
    result={}
    for mod in sorted(ROOT.iterdir()):
        if not (mod/'src').is_dir():continue
        if target=='desktop' and mod.name not in ('hearth-core','common-jni') and not mod.name.startswith(('desktop','hearth-tts')):continue
        if target=='android' and mod.name.startswith('desktop'):continue
        for p in sorted((mod/'src').rglob('*')):
            if not p.is_file() or p.suffix not in {'.kt','.java','.cpp','.cc','.c','.h','.hpp','.rs','.mm'}:continue
            rel=p.relative_to(ROOT).as_posix()
            source_set=p.relative_to(mod/'src').parts[0]
            if 'test' in source_set.lower():continue
            if target=='desktop' and mod.name=='common-jni' and p.suffix in {'.kt','.java'} and (source_list is None or rel not in source_list):continue
            if source_list is not None and p.suffix in {'.kt','.java'} and rel not in source_list:continue
            s=p.read_text(errors='replace')
            match=PKG.search(s)
            pkg=match[1] if match else ''
            if not pkg and p.suffix in {'.kt','.java'}:pkg='(default package)'
            node=pkg if pkg else mod.name+':native/'+p.parent.relative_to(mod/'src').as_posix()
            result[rel]={'path':rel,'module':mod.name,'sourceSet':source_set,'package':pkg,'node':node,
                         'sha256':hashlib.sha256(p.read_bytes()).hexdigest(),'symbols':DECL.findall(s),'imports':IMP.findall(s),'include':re.findall(r'^\s*#\s*include\s*["<]([^">]+)[">]',s,re.M)}
    if target=='desktop':
        p=ROOT/'scripts/desktop/build-native.py'
        rel=p.relative_to(ROOT).as_posix()
        result[rel]={'path':rel,'module':'desktop-runtime','sourceSet':'native-build','package':'',
                     'node':'desktop-runtime:native/build','sha256':hashlib.sha256(p.read_bytes()).hexdigest(),
                     'symbols':['prepare_translation','prepare_translation_header'],'imports':[],'include':[]}
    return result

def load_classes(paths):
    out={};errors=[]
    for path in paths:
        p=Path(path)
        if not p.exists():errors.append('Missing class output: '+path);continue
        if p.is_dir():
            entries=((str(f),f.read_bytes()) for f in sorted(p.rglob('*.class')))
        else:
            with zipfile.ZipFile(p) as z:
                entries=[(n,z.read(n)) for n in sorted(z.namelist()) if n.endswith('.class')]
        for n,b in entries:
            try:
                name,src,refs,members,calls,native=class_info(b)
                if name in out and out[name]!=(src,refs,members,calls,native):errors.append('Conflicting compiled class '+name)
                out[name]=(src,refs,members,calls,native)
            except Exception as e:errors.append(n+': '+str(e))
    return out,errors

def build(paths,variant,target="android",source_list=None):
    files=source_inventory(target,source_list)
    by_package=collections.defaultdict(list);by_symbol=collections.defaultdict(list);by_filename=collections.defaultdict(list)
    for path,f in files.items():
        by_package[f['package']].append(path);by_filename[Path(path).name].append(path)
        for symbol in f['symbols']:by_symbol[f['package']+'.'+symbol].append(path)
    imports=set();includes=set()
    for path,f in files.items():
        for imp in f['imports']:
            candidates=by_package.get(imp[:-2],[]) if imp.endswith('.*') else by_symbol.get(imp,[])
            if not candidates and not imp.endswith('.*'):
                q=imp
                while '.' in q and not candidates:
                    q=q.rsplit('.',1)[0];candidates=by_symbol.get(q,[])
            for dest in candidates:
                if dest!=path:imports.add((path,dest))
        for inc in f['include']:
            candidates=[x for x in by_filename.get(Path(inc).name,[]) if files[x]['module']==f['module']]
            exact=[x for x in candidates if x==str(Path(path).parent/ inc)]
            if not candidates:
                # Cross-module header lookup requires a unique matching include suffix.
                candidates=[x for x in by_filename.get(Path(inc).name,[]) if x.endswith('/'+inc)]
            if len(exact or candidates)==1:
                dest=(exact or candidates)[0]
                if dest!=path:includes.add((path,dest))
    classes,errors=load_classes(paths)
    mapping={};unmapped=[];generated=[]
    pending=[]
    for name,(src,refs,members,calls,native) in classes.items():
        pkg=name.rsplit('/',1)[0].replace('/','.') if '/' in name else '(default package)'
        candidates=[p for p in by_filename.get(src,[]) if files[p]['package']==pkg and files[p]['sourceSet'] not in ('play' if variant=='foss' else 'foss',)]
        if len(candidates)==1:mapping[name]=candidates[0]
        else:pending.append((name,src,pkg,candidates))
    # Kotlin inline/lambda and coroutine classes sometimes carry the inlined
    # library's SourceFile. Resolve their real enclosing compiled owner instead.
    for name,src,pkg,candidates in pending:
        owner=name
        while '$' in owner and owner not in mapping:owner=owner.rsplit('$',1)[0]
        if owner in mapping:
            mapping[name]=mapping[owner];continue
        base=name.rsplit('/',1)[-1].split('$')[0]
        if base in ('R','BuildConfig') and pkg.startswith(('com.sal7one.transiber','com.sal7one.common_jni','com.sal7one.hearth')):
            generated.append({'class':name,'kind':'android-build-generated'});continue
        if pkg.startswith(('com.sal7one.transiber','com.sal7one.common_jni','com.sal7one.hearth')):
            unmapped.append({'class':name,'source':src,'candidates':candidates})
    compiled=set();member_edges=set();call_edges=set()
    for name,(src,refs,members,calls,native) in classes.items():
        a=mapping.get(name)
        if a:
            for ref in refs:
                b=mapping.get(ref)
                if b and a!=b:compiled.add((a,b))
            for target_class,member,descriptor in members:
                b=mapping.get(target_class)
                if b and a!=b:member_edges.add((a,b,target_class.replace('/','.'),member,descriptor))
            for caller,caller_descriptor,offset,opcode,target_class,callee,callee_descriptor in calls:
                b=mapping.get(target_class)
                if b:call_edges.add((a,b,name.replace('/','.'),caller,caller_descriptor,offset,opcode,target_class.replace('/','.'),callee,callee_descriptor))
    # JNI source linkage: static exported names and explicit RegisterNatives tables.
    # Overload suffixes are resolved from JVM descriptors. Ambiguous/missing links stay visible.
    def jni_mangle(value):
        return ''.join('_' if c=='/' else '_1' if c=='_' else '_2' if c==';' else '_3' if c=='[' else c if c.isascii() and c.isalnum() else '_0%04x'%ord(c) for c in value)
    exports=collections.defaultdict(list)
    registered=collections.defaultdict(list)
    macro_prefixes=collections.defaultdict(set)
    for path in files:
        if Path(path).suffix not in {'.cpp','.cc','.c','.h','.hpp','.mm'}:continue
        src=(ROOT/path).read_text(errors='replace')
        for m in re.finditer(r'^\s*#define\s+(\w+)\(name\)\s+(Java_[A-Za-z0-9_]+)##name\b',src,re.M):
            macro_prefixes[m[1]].add(m[2])

    for path,f in files.items():
        if Path(path).suffix not in {'.cpp','.cc','.c','.h','.hpp','.mm','.rs'} and path!='scripts/desktop/build-native.py':continue
        src=(ROOT/path).read_text(errors='replace')
        for m in re.finditer(r'\b(Java_[A-Za-z0-9_]+)(?:<[^>]*>)?\s*\(',src):
            # Match a declaration/definition following an export ABI marker, not a call.
            before=src[max(0,m.start()-180):m.start()]
            if not re.search(r'(?:JNIEXPORT[^;{}]*JNICALL\s*|extern\s+"system"\s+fn\s*)$',before):continue
            exports[m[1]].append((path,src.count('\n',0,m.start())+1,m[1]))
        for m in re.finditer(r'JNIEXPORT\s+\w+\s+JNICALL\s+(\w+)\((\w+)\)\s*\(',src):
            prefixes=macro_prefixes.get(m[1],set())
            for prefix in prefixes:
                # build-native.py transforms the CPU translation JNI source for desktop.
                if path=='scripts/desktop/build-native.py' and not prefix.endswith('_LocalTranslationNative_'):continue
                symbol=prefix+m[2]
                exports[symbol].append((path,src.count('\n',0,m.start())+1,symbol))
        # CommonJni registers an explicit table against this single class.
        if 'gCommonJniMethods' in src and 'RegisterNatives(commonJniClass, gCommonJniMethods' in src:
            match=re.search(r'commonJniClass\s*=\s*env->FindClass\("([^"]+)"\)',src)
            if match:
                for m in re.finditer(r'\{\s*"([^"]+)"\s*,\s*"([^"]+)"\s*,\s*reinterpret_cast<void\*>\((\w+)\)',src):
                    registered[(match[1],m[1],m[2])].append((path,src.count('\n',0,m.start())+1,m[3]))
    jni=[];unlinked=[]
    for owner,(_,_,_,_,methods) in classes.items():
        a=mapping.get(owner)
        if not a:continue
        for method,desc in sorted(methods):
            base='Java_'+jni_mangle(owner)+'_'+jni_mangle(method)
            long=base+'__'+jni_mangle(desc[1:desc.index(')')])
            hits=registered.get((owner,method,desc),[]) or exports.get(long,[]) or exports.get(base,[])
            if target=='desktop' and len(hits)>1:
                # CMake desktop stages and magpie_install select desktop-runtime C++ wrappers;
                # the same exported symbol in the Android TTS module is the other platform.
                desktop=[h for h in hits if h[0].startswith('desktop-runtime/src/main/cpp/')]
                if len(desktop)==1:hits=desktop
                if owner.endswith('/LocalTranslationNative'):
                    generated=[h for h in hits if h[0]=='scripts/desktop/build-native.py']
                    if len(generated)==1:hits=generated
            if len(hits)==1:
                path,line,symbol=hits[0]
                jni.append([a,path,owner.replace('/','.'),method,desc,line,symbol])
            else:unlinked.append([a,owner.replace('/','.'),method,desc,hits])
    if target=='desktop':
        generator='scripts/desktop/build-native.py'
        for source in ['common-jni/src/main/cpp/translation/translation_jni.cpp','common-jni/src/main/cpp/translation/text_model.h']:
            if source in files and source in (ROOT/generator).read_text():
                includes.add((generator,source))
    # Strict target rules; no per-file allowlist and no suppressed failures.
    violations=[]
    for a,b in sorted(compiled):
        ap,bp=files[a]['package'],files[b]['package']
        if files[a]['module'] in {'hearth-core','desktop-data','desktop-runtime','desktop-media','desktop-service','desktop-integration'} and files[b]['module']=='desktopApp':
            violations.append({'rule':'desktop-library-must-not-depend-on-application','from':a,'to':b})
        if (ap.startswith('com.sal7one.hearth.core') or ap.startswith('com.sal7one.transiber.platform.android.')) and (bp.startswith('com.sal7one.transiber.ui.') or bp=='com.sal7one.transiber.ui'):
            violations.append({'rule':'lower-layer-must-not-reference-ui','from':a,'to':b})
        if (ap.startswith('com.sal7one.transiber.ui.') or ap=='com.sal7one.transiber.ui') and bp.startswith('com.sal7one.transiber.platform.android.engines.'):
            violations.append({'rule':'ui-must-not-reference-engine-adapter','from':a,'to':b})
    for a,b,target_class,member,descriptor in sorted(member_edges):
        ap=files[a]['package']
        if not (ap.startswith(('com.sal7one.transiber.ui.','com.sal7one.hearth.desktop.ui.')) or ap=='com.sal7one.transiber.ui'):continue
        native=target_class.startswith(('com.sal7one.common_jni.','com.sal7one.hearth.tts.'))
        if native and any(part in target_class for part in ('Engine','Session','Translator')) and member in {
            '<init>','open','createEngine','synthesize','translate','recognize','load','start','engine'
        }:
            violations.append({'rule':'ui-must-not-call-native-runtime','from':a,'to':b,'member':target_class+'.'+member})
        if ('TranslationModelRegistry$Registration' in target_class or 'LocalVoiceFamily' in target_class) and member in {
            'getOpen','getCreateEngine','getCreateEngine$app_fossQa','getOpen$app_fossQa'
        }:
            violations.append({'rule':'ui-must-not-call-registered-engine-factory','from':a,'to':b,'member':target_class+'.'+member})
    # Every Android source must belong to an explicit architecture namespace.
    # Public manifest components are platform entrypoints by definition, not a
    # list of tolerated violations. Their dependencies remain audited.
    component_names=set()
    ns='{http://schemas.android.com/apk/res/android}'
    for manifest in sorted((ROOT/'app/src').rglob('AndroidManifest.xml')):
        for e in ET.parse(manifest).iter():
            if e.tag in ('application','activity','service','receiver','provider','activity-alias'):
                name=e.get(ns+'name','')
                if name.startswith('.'):name='com.sal7one.transiber'+name
                if name:component_names.add(name)
    for path,f in files.items():
        pkg=f['package']
        if f['module']=='app' and pkg.startswith('com.sal7one.transiber'):
            if not pkg.startswith(('com.sal7one.transiber.ui.','com.sal7one.transiber.platform.',
                                   'com.sal7one.transiber.inputs.','com.sal7one.transiber.outputs.',
                                   'com.sal7one.transiber.features.','com.sal7one.transiber.application.')) and pkg!='com.sal7one.transiber.ui':
                if not any(pkg+'.'+symbol in component_names for symbol in f['symbols']):
                    violations.append({'rule':'source-outside-architecture-namespace','from':path,'to':pkg})
        if pkg.startswith('com.sal7one.hearth.core'):
            for imp in f['imports']:
                if imp.startswith(('android.','androidx.compose.','com.sal7one.transiber.')):
                    violations.append({'rule':'core-must-not-depend-on-android-ui','from':path,'to':imp})
    modules=collections.Counter(f['module'] for f in files.values())
    owners=collections.Counter(mapping.values())
    return {'schema':1,'target':target,'variant':variant,'files':list(files.values()),'modules':dict(modules),
            'sourceImportEdges':[list(e) for e in sorted(imports)],'nativeIncludeEdges':[list(e) for e in sorted(includes)],
            'jniSourceLinks':sorted(jni),'unlinkedNativeMethods':sorted(unlinked),'compiledEdges':[list(e) for e in sorted(compiled)],'compiledMemberReferences':[list(e) for e in sorted(member_edges)],'compiledCalls':[list(e) for e in sorted(call_edges)],'compiledClassCount':len(classes),
            'mappedClassCount':len(mapping),'mappedSourceFiles':len(owners),'unmappedClasses':unmapped,'generatedClasses':generated,
            'sourceOnlyFiles':[p for p in files if p not in owners], 'errors':errors,'violations':violations,'manifestEntrypoints':sorted(component_names)}

def render(data,out):
    out.mkdir(parents=True,exist_ok=True)
    (out/'architecture.json').write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
    files={x['path']:x for x in data['files']}
    def group(f):
        pkg=f['package']
        if pkg.startswith('com.sal7one.transiber.'):return pkg.removeprefix('com.sal7one.transiber.')
        if pkg.startswith('com.sal7one.hearth.core'):return pkg.replace('com.sal7one.hearth.core','core',1)
        if pkg.startswith('com.sal7one.common_jni'):return pkg.replace('com.sal7one.common_jni','engines',1)
        return pkg or f['node']
    counts=collections.Counter(group(f) for f in files.values())
    edges=collections.Counter((group(files[a]),group(files[b])) for a,b in data['compiledEdges'] if group(files[a])!=group(files[b]))
    ids={g:'n'+str(i) for i,g in enumerate(sorted(counts))}
    lines=['flowchart LR']+[f'  {ids[g]}["{g} ({n} files)"]' for g,n in sorted(counts.items())]+[f'  {ids[a]} -->|{n}| {ids[b]}' for (a,b),n in sorted(edges.items())]
    def layer(f):
        pkg=f['package']
        if pkg.startswith('com.sal7one.hearth.core'):return 'core'
        if pkg.startswith('com.sal7one.common_jni') or f['module'].startswith('hearth-tts'):return 'engines'
        if pkg.startswith('com.sal7one.transiber.'):
            suffix=pkg.removeprefix('com.sal7one.transiber.')
            if suffix.startswith('platform.android.'):return '.'.join(suffix.split('.')[:3])
            if suffix=='ui' or suffix.startswith(('ui.','features.','inputs.','outputs.','application.')):return suffix.split('.')[0]
        if f['module']=='app':return 'platform.entrypoints'
        if f['module']=='desktopApp':return 'desktop.ui' if '.ui.' in pkg or pkg.endswith('.ui') else 'desktop.application'
        return f['module']
    for f in files.values(): f['layer']=layer(f)
    # Reject cross-layer cycles, while allowing cohesive value types within one layer.
    outgoing=collections.defaultdict(set)
    for a,b in data['compiledEdges']:outgoing[a].add(b)
    indices={};low={};stack=[];active=set();components=[]
    def visit(v):
        indices[v]=low[v]=len(indices)
        stack.append(v);active.add(v)
        for w in sorted(outgoing.get(v,())):
            if w not in indices:
                visit(w);low[v]=min(low[v],low[w])
            elif w in active:low[v]=min(low[v],indices[w])
        if low[v]==indices[v]:
            group=[]
            while True:
                w=stack.pop();active.remove(w);group.append(w)
                if w==v:break
            components.append(sorted(group))
    for v in sorted(files):
        if v not in indices:visit(v)
    data['crossLayerCycles']=[group for group in components
        if len({files[x]['layer'] for x in group})>1]
    for group in data['crossLayerCycles']:
        data['violations'].append({'rule':'no-cross-layer-cycle','from':group[0],'to':', '.join(group[1:])})
    layers=collections.Counter(f['layer'] for f in files.values())
    layer_edges=collections.Counter((layer(files[a]),layer(files[b])) for a,b in data['compiledEdges'] if layer(files[a])!=layer(files[b]))
    layer_ids={g:'l'+str(i) for i,g in enumerate(sorted(layers))}
    (out/'actual-layers.mmd').write_text('\n'.join(['flowchart LR']+[f'  {layer_ids[g]}["{g} ({n} files)"]' for g,n in sorted(layers.items())]+[f'  {layer_ids[a]} -->|{n}| {layer_ids[b]}' for (a,b),n in sorted(layer_edges.items())])+'\n')
    data['layers']=[{'name':g,'files':n} for g,n in sorted(layers.items())]
    data['layerEdges']=[{'from':a,'to':b,'references':n} for (a,b),n in sorted(layer_edges.items())]
    (out/'architecture.json').write_text(json.dumps(data,ensure_ascii=False,indent=2)+'\n')
    (out/'actual-packages.mmd').write_text('\n'.join(lines)+'\n')
    # A standalone clickable source browser. Edges are actual compiled file
    # relationships; selecting any file or package expands its full reachable graph.
    blob=json.dumps(data,ensure_ascii=False,separators=(',',':')).replace('</','<\\/')
    page=HTML.replace('__DATA__',blob)
    (out/'index.html').write_text(page)
    report=['# Architecture evidence','',f'Variant: {data["variant"]}',f'Source files: {len(files)}',f'Compiled classes mapped: {data["mappedClassCount"]}/{data["compiledClassCount"]}',f'Compiled source relationships: {len(data["compiledEdges"])}',f'Internal JVM invoke sites: {len(data["compiledCalls"])}',f'JNI source links: {len(data["jniSourceLinks"])}',f'Unlinked native methods: {len(data["unlinkedNativeMethods"])}',f'Uncompiled/source-only files: {len(data["sourceOnlyFiles"])}',f'Boundary violations: {len(data["violations"])}',f'Cross-layer cycles: {len(data["crossLayerCycles"])}','',
            '## Boundary failures']+[f'- {v["rule"]}: `{v["from"]}` → `{v["to"]}`' for v in data['violations']]
    report+=['','## Scope limitations','- Source imports include wildcard candidates, not verified invocations.','- JVM edges include class/type references, not a dynamic execution trace.','- Native include and JNI symbol links are source-level, not native runtime dispatch traces.','- Source-only files are retained and visible, not claimed compiled.','- This is evidence of the current implementation, not a target architecture certification.']
    feature_dir=out/'features';feature_dir.mkdir(exist_ok=True)
    roots=collections.defaultdict(list)
    for f in files.values():
        package=f['package']
        for prefix in ('com.sal7one.hearth.desktop.ui.screens.','com.sal7one.transiber.features.','com.sal7one.transiber.ui.'):
            if package.startswith(prefix):
                name=package[len(prefix):].split('.')[0]
                roots[prefix+name].append(f['path'])
                break
    outgoing=collections.defaultdict(set)
    for a,b in data['compiledEdges']+data['nativeIncludeEdges']+[e[:2] for e in data['jniSourceLinks']]:outgoing[a].add(b)
    feature_index=[]
    for package,paths in sorted(roots.items()):
        reached=set(paths);queue=collections.deque(paths)
        while queue:
            for b in outgoing[queue.popleft()]:
                if b not in reached:reached.add(b);queue.append(b)
        name=package.replace('com.sal7one.','')
        subset={**data,'files':[files[x] for x in sorted(reached)],
            'compiledEdges':[e for e in data['compiledEdges'] if e[0] in reached and e[1] in reached],
            'compiledMemberReferences':[e for e in data['compiledMemberReferences'] if e[0] in reached and e[1] in reached],
            'jniSourceLinks':[e for e in data['jniSourceLinks'] if e[0] in reached and e[1] in reached],'unlinkedNativeMethods':[e for e in data['unlinkedNativeMethods'] if e[0] in reached],
            'compiledCalls':[], 'callEvidence':'../architecture.json',
            'sourceImportEdges':[e for e in data['sourceImportEdges'] if e[0] in reached and e[1] in reached],
            'nativeIncludeEdges':[e for e in data['nativeIncludeEdges'] if e[0] in reached and e[1] in reached],
            'featureRoots':sorted(paths)}
        (feature_dir/(name+'.json')).write_text(json.dumps(subset,ensure_ascii=False,indent=2)+'\n')
        feature_index.append({'package':package,'roots':len(paths),'reachableFiles':len(reached),'compiledEdges':len(subset['compiledEdges']),'file':name+'.json'})
    (feature_dir/'index.json').write_text(json.dumps(feature_index,ensure_ascii=False,indent=2)+'\n')
    (out/'report.md').write_text('\n'.join(report)+'\n')

HTML=r'''<!doctype html><html lang="zh-Hant"><meta charset="utf-8"><title>Hearth · actual source architecture</title><style>
*{box-sizing:border-box}body{margin:0;font:14px system-ui,sans-serif;color:#201e1d;background:#f5ead8}header{padding:24px 28px;background:#f9f4ed;border-bottom:1px solid #d3c7b5}h1{margin:0 0 8px;font-size:24px}main{display:grid;grid-template-columns:300px 1fr;min-height:75vh}aside{padding:18px;border-right:1px solid #d3c7b5;overflow:auto;max-height:88vh}section{padding:24px;min-width:0}input,select,button{font:inherit;padding:9px;border:1px solid #b3a898;border-radius:7px;background:#f9f4ed;color:inherit}input,select{width:100%;margin:4px 0}button{cursor:pointer}#nodes button{width:100%;text-align:left;margin:3px 0;word-break:break-word}small{color:#645c50}#graph{overflow:auto;background:#f9f4ed;border-radius:12px;border:1px solid #d3c7b5}#graph svg{display:block}table{border-collapse:collapse;width:100%;font-size:12px}td,th{border-bottom:1px solid #ddd0bc;text-align:left;padding:6px;overflow-wrap:anywhere}a{color:#934719}details{margin:12px 0}pre{white-space:pre-wrap;overflow-wrap:anywhere}.fail{color:#9c3a22}#summary{line-height:1.6} @media(max-width:720px){main{grid-template-columns:1fr}aside{max-height:250px;border-right:0;border-bottom:1px solid #d3c7b5}section{padding:12px}}
</style><header><h1>Hearth · 真實原始碼架構</h1><div id="summary"></div></header><main><aside><label>搜尋套件、功能或檔案<input id="search" placeholder="TypedTranslateScreen / OCR / voice"></label><label>關係來源<select id="kind"><option value="compiledEdges">編譯後類別依賴</option><option value="sourceImportEdges">原始碼 import（候選）</option><option value="nativeIncludeEdges">原生 include</option></select></label><label>瀏覽層級<select id="level"><option value="layer">責任層級</option><option value="package">套件</option><option value="file">原始檔</option></select></label><label>展開深度<select id="depth"><option value="1">直接依賴</option><option value="2">兩層</option><option value="99">全部可達依賴</option></select></label><button id="all">全工程責任層級總覽</button><div id="nodes"></div></aside><section><h2 id="title"></h2><p id="desc"></p><div id="graph"></div><details open><summary>依賴清單與來源檔案</summary><div id="edges"></div></details><details><summary>架構規則違反 / 未編譯來源</summary><pre id="issues"></pre></details></section></main><script>
const D=__DATA__, F=new Map(D.files.map(f=>[f.path,f])), $=x=>document.getElementById(x);
const esc=s=>String(s).replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const label=s=>s.replace(/^com.sal7one.transiber\./,"").replace(/^com.sal7one.hearth.core/,"core").replace(/^com.sal7one.common_jni/,"engines");
let selected=null; if(!D.compiledEdges.length) $("kind").value="sourceImportEdges";
$("summary").textContent=`${D.files.length} 個原始檔 · ${D.mappedClassCount}/${D.compiledClassCount} 個已對應編譯類別 · ${D.compiledEdges.length} 條實際檔案依賴 · ${D.violations.length} 項邊界違反`;
$("issues").textContent=JSON.stringify({violations:D.violations,unmappedClasses:D.unmappedClasses,generatedClasses:D.generatedClasses,sourceOnlyFiles:D.sourceOnlyFiles,errors:D.errors},null,2);
const memberIndex=new Map();
for(const [a,b,owner,member,descriptor] of D.compiledMemberReferences){const k=JSON.stringify([a,b]);if(!memberIndex.has(k))memberIndex.set(k,[]);memberIndex.get(k).push([owner,member,descriptor]);}
function key(p){let level=$("level").value;return level==="file"?p:level==="layer"?F.get(p).layer:F.get(p).node}
function evidence(a,b){const members=$("kind").value==="compiledEdges"?memberIndex.get(JSON.stringify([a,b]))||[]:[];return `<tr><td>${esc(a)}</td><td>${esc(b)}${members.length?`<details><summary>${members.length} 筆編譯成員引用</summary><pre>${esc(members.map(([owner,member,descriptor])=>owner+"."+member+" "+descriptor).join("\n"))}</pre></details>`:""}</td></tr>`;}
function entries(){let keys=[...new Set(D.files.map(f=>key(f.path)))].sort();let q=$("search").value.toLowerCase();return keys.filter(k=>k.toLowerCase().includes(q)||D.files.some(f=>key(f.path)===k&&f.path.toLowerCase().includes(q))).slice(0,500)}
function list(){let n=$("nodes");n.replaceChildren();for(let k of entries()){let b=document.createElement("button");b.textContent=label(k);b.onclick=()=>{selected=k;draw()};n.append(b)}}
function draw(){
 let edges=D[$("kind").value], grouped=new Map();
 for(let [a,b] of edges){let x=key(a),y=key(b);if(x===y)continue;let id=JSON.stringify([x,y]);if(!grouped.has(id))grouped.set(id,[]);grouped.get(id).push([a,b])}
 let nodes=new Set(),dist=new Map(),limit=Number($("depth").value);
 if(selected){nodes.add(selected);dist.set(selected,0);let q=[selected];while(q.length){let x=q.shift(),d=dist.get(x);if(d>=limit)continue;for(let [id] of grouped){let [a,b]=JSON.parse(id);if(a===x&&!dist.has(b)){dist.set(b,d+1);nodes.add(b);q.push(b)}}}}
 else{for(let f of D.files)nodes.add(key(f.path))}
 let show=[...nodes].sort((a,b)=>(dist.get(a)||0)-(dist.get(b)||0)||a.localeCompare(b));
 let actual=[...grouped].map(([id,refs])=>({pair:JSON.parse(id),refs})).filter(e=>nodes.has(e.pair[0])&&nodes.has(e.pair[1]));
 $("title").textContent=selected?label(selected):"全工程實際依賴";$("desc").textContent=`${show.length} 個節點 · ${actual.length} 條關係；箭頭表示來源程式碼或編譯類別依賴，不等同執行順序。`;
 // Grid layout remains deterministic even for cyclic dependencies.
 const cols=selected?Math.max(1,Math.min(4,Math.max(0,...dist.values())+1)):4, W=350,H=56, pad=18;
 let per=Array.from({length:cols},()=>0),pos=new Map();
 show.forEach((k,i)=>{let c=selected?Math.min(cols-1,dist.get(k)||0):i%cols;let r=per[c]++;pos.set(k,[pad+c*W,pad+r*H])});
 let width=cols*W+pad,height=Math.max(...per,1)*H+pad*2;
 let lines=actual.map(e=>{let [a,b]=e.pair,[x,y]=pos.get(a),[u,v]=pos.get(b);return `<path d="M ${x+310} ${y+20} C ${x+330} ${y+20}, ${u-20} ${v+20}, ${u} ${v+20}" fill="none" stroke="#934719" stroke-opacity=".29" marker-end="url(#a)"><title>${esc(label(a)+" → "+label(b)+" ("+e.refs.length+")")}</title></path>`}).join("");
 let boxes=show.map((k,i)=>{let [x,y]=pos.get(k),name=label(k),count=D.files.filter(f=>key(f.path)===k).length;return `<g data-node="${i}" style="cursor:pointer"><rect x="${x}" y="${y}" width="310" height="40" rx="8" fill="${k===selected?"#ffe1d0":"#f9f4ed"}" stroke="#b6a58f"/><text x="${x+9}" y="${y+16}" font-size="11">${esc(name.length>48?"…"+name.slice(-47):name)}</text><text x="${x+9}" y="${y+31}" font-size="10" fill="#645c50">${count} files</text><title>${esc(k)}</title></g>`}).join("");
 $("graph").innerHTML=`<svg width="${width}" height="${height}" viewBox="0 0 ${width} ${height}"><defs><marker id="a" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="5" markerHeight="5" orient="auto"><path d="M0 0L10 5L0 10z" fill="#934719"/></marker></defs>${lines}${boxes}</svg>`;
 $("graph").querySelectorAll("[data-node]").forEach(n=>n.onclick=()=>{selected=show[Number(n.dataset.node)];draw()});
 $("edges").innerHTML=actual.map(e=>`<details><summary>${esc(label(e.pair[0]))} → ${esc(label(e.pair[1]))} (${e.refs.length})</summary><table>${e.refs.map(([a,b])=>evidence(a,b)).join("")}</table></details>`).join("")||"沒有此種類的已知依賴。";
}
$("search").oninput=list;$("kind").onchange=draw;$("depth").onchange=draw;$("level").onchange=()=>{selected=null;list();draw()};$("all").onclick=()=>{$("level").value="layer";selected=null;list();draw()};list();draw();
</script></html>'''

if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('--classes',action='append',default=[])
    p.add_argument('--variant',choices=['foss','play'],default='foss')
    p.add_argument('--out',required=True,type=Path)
    p.add_argument('--strict',action='store_true')
    p.add_argument('--target',choices=['android','desktop'],default='android')
    p.add_argument('--source-list',type=Path,help='Exact compiler input paths relative to source root')
    args=p.parse_args()
    data=build(args.classes,args.variant,args.target,set(args.source_list.read_text().splitlines()) if args.source_list else None)
    render(data,args.out)
    print(f'{len(data["files"])} source files; {data["mappedClassCount"]}/{data["compiledClassCount"]} mapped classes; {len(data["compiledEdges"])} compiled edges; {len(data["violations"])} boundary violations')
    if args.strict and (not args.classes or not any(f.startswith('app/src/main/' if args.target=='android' else 'desktopApp/src/desktopMain/') and f not in data['sourceOnlyFiles'] for f in [x['path'] for x in data['files']]) or not data['compiledEdges'] or data['errors'] or data['violations'] or data['unmappedClasses'] or data['unlinkedNativeMethods']):raise SystemExit(1)
