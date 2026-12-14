#!/usr/bin/env python3
"""Synchronize the two existing contracts with the product atlas and actual source files."""
import argparse, collections, hashlib, json, pathlib, re
P=pathlib.Path
ROOT=P(__file__).resolve().parents[2]
catalog=P(__file__).with_name("product-features.json")
specs=json.loads(catalog.read_text())
targets=['android','desktop']
roots={'android':ROOT/'app/src/main/java/com/sal7one/transiber/ui',
        'desktop':ROOT/'desktopApp/src/desktopMain/kotlin/com/sal7one/hearth/desktop/ui'}
docs=[ROOT/'docs/ANDROID_TWO_PAGE_PRODUCT_CONTRACT.md',ROOT/'docs/LANGUAGE_WORKSPACE_ARCHITECTURE.md']
def digest(f):return hashlib.sha256(f.read_bytes()).hexdigest()
def relative(f):return f.relative_to(ROOT).as_posix()
def inventory():
    index=collections.defaultdict(list)
    for src in ROOT.glob('*/src'):
        for f in src.rglob('*'):
            if f.suffix not in ('.kt','.java','.cpp','.mm','.h'):continue
            name=f.relative_to(src).parts[0]
            if 'test' in name.lower():continue
            index[f.name].append(f)
    return index
def owner(platform,name,index):
    if '/' in name:
        file=ROOT/name
        if file not in index[file.name]:raise ValueError((platform,name))
        return file
    options=index[name]
    if len(options)>1:
        options=[p for p in options if (p.relative_to(ROOT).parts[0].startswith('desktop'))==(platform=='desktop')]
    if len(options)!=1:raise ValueError((name,platform,[relative(p) for p in options]))
    return options[0]
def validate_bindings(feature,paths):
    names=feature.get("bindings",{})
    for t,files in paths.items():
        if files and not any(f.name in names for f in files):
            raise ValueError((feature['id'],t,'No bound entry'))
    for name,symbols in names.items():
        owners={p for ps in paths.values() for p in ps if p.name==name}
        if not owners or not symbols:raise ValueError((feature['id'],name))
        for f in owners:
            src=f.read_text()
            for fn in symbols:
                if not re.search(r'\bfun\s+(?:[\w.]+\.)?'+re.escape(fn)+r'\s*\(',src):
                    raise ValueError((feature['id'],relative(f),fn))
def contracts():
    if len(set(f['id'] for f in specs))!=len(specs):raise ValueError("Duplicate product feature")
    index=inventory()
    bound={}
    for feature in specs:
        if not feature['action'].strip():raise ValueError(feature['id'])
        bound[feature['id']]={t:[owner(t,n,index) for n in feature[t]] for t in targets}
        validate_bindings(feature,bound[feature["id"]])
    # The inventory also tracks UI helpers not used as atlas entry points.
    entry=re.compile(r'@Composable|:\s*(?:ComponentActivity|AppCompatActivity|Activity)\b|setContentView\(')
    ui={t:sorted(f for f in root.parent.rglob('*.kt') if root in f.parents or entry.search(f.read_text()))
        for t,root in roots.items()}
    files={p for values in bound.values() for ps in values.values() for p in ps}|{p for ps in ui.values() for p in ps}
    fingerprint=hashlib.sha256((digest(catalog)+'\n'+'\n'.join(relative(f)+' '+digest(f) for f in sorted(files))).encode()).hexdigest()
    return bound,ui,fingerprint
START='<!-- HEARTH-PRODUCT-BEGIN -->'
END='<!-- HEARTH-PRODUCT-END -->'
def content(bound,ui,fp,technical):
    lines=[START,'## 工作区交互与代码对照','',
       '从 [产品功能清单](../scripts/architecture/product-features.json) 同步。'+
       ('[交互规范](ANDROID_TWO_PAGE_PRODUCT_CONTRACT.md)' if technical else '[代码架构](LANGUAGE_WORKSPACE_ARCHITECTURE.md)')+
       ' 使用相同的功能编号。','',f'本次跟踪 Android {len(ui["android"])} 个和桌面 {len(ui["desktop"])} 个界面源文件。源码指纹 '+f'\x60{fp}\x60。','']
    for f in specs:
        key=f['id']
        lines.extend([f'### {key} · '+f['title'],'',f['action'],''])
        for t in targets:
            paths=bound[key][t]
            label='Android' if t=='android' else '桌面'
            if not paths:continue
            if not technical:paths=paths[:2]
            lines.append('- '+label+' · '+'、'.join('['+p.stem+'](../'+relative(p)+')' for p in paths))
            if technical:
                calls=[chr(96)+p.stem+'.'+fn+'()'+chr(96) for p in paths for fn in f['bindings'].get(p.name,[])]
                lines.append('  - 关键入口 · '+'、'.join(calls))
        lines.append('')
    lines.append(END)
    return '\n'.join(lines)
def update(path,block):
    before=path.read_text()
    if START not in before and END not in before:return before.rstrip()+'\n\n'+block+'\n'
    if before.count(START)!=1 or before.count(END)!=1:raise ValueError(path)
    if before.index(START)>before.index(END):raise ValueError(path)
    return before[:before.index(START)]+block+before[before.index(END)+len(END):]
def main():
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument('--write',action='store_true')
    cli.add_argument('--inventory',type=P)
    args=cli.parse_args()
    bound,ui,fp=contracts()
    pending={path:update(path,content(bound,ui,fp,n==1)) for n,path in enumerate(docs)}
    for path,s in pending.items():
        if s!=path.read_text():
            if not args.write:raise SystemExit('Stale interaction or code map. Run python3 scripts/architecture/sync-workspace.py --write')
            path.write_text(s)
    if args.inventory:
        rows=[]
        for t,files in ui.items():
            for f in files:
                s=f.read_text()
                rows.append(dict(platform=t,path=relative(f),sha256=digest(f),section=str(f.relative_to(roots[t]).parent) if roots[t] in f.parents else 'platform-entry',
                    features=[key for key,data in bound.items() if f in data[t]],
                    composables=re.findall(r'@Composable\s+(?:(?:internal|private|public|inline|override)\s+)*fun\s+(\w+)',s),
                    checks={k:len(re.findall(v,s)) for k,v in {
                        'literal_colors':r'Color\(0x','fixed_text_sizes':r'\d+\.sp\b',
                        'fixed_heights':r'\.height\(\d+\.dp','dialog':r'AlertDialog\(',
                        'icon_without_description':r'Icon\([^,\n]+,\s*null[,\)]',
                        'technical_text':r'Text\([^\n]*(?:sha256|provenance.source|licenseUrl)',
                        'theme':r'(?:AppDesign|HearthCard|HearthTheme|HearthType|MaterialTheme|glassPanel)\b'
                    }.items()}))
        args.inventory.write_text(json.dumps(dict(fingerprint=fp,files=rows),ensure_ascii=False,indent=2)+'\n')
    print('Product features',len(specs),'Android',len(ui['android']),'Desktop',len(ui['desktop']),fp)
if __name__=='__main__':main()
