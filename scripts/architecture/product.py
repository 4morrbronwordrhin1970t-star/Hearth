#!/usr/bin/env python3
"""Generate the product/feature atlas from exact compiler-owned files. No guessed edges."""
import argparse,collections,hashlib,json,html
from pathlib import Path
ROOT=Path(__file__).resolve().parents[2]
parser=argparse.ArgumentParser()
parser.add_argument('--android',type=Path,required=True)
parser.add_argument('--desktop',type=Path,required=True)
parser.add_argument('--out',type=Path,required=True)
args=parser.parse_args()
import subprocess,sys
subprocess.run([sys.executable,str(Path(__file__).with_name('sync-workspace.py'))],check=True)
features=json.loads(Path(__file__).with_name('product-features.json').read_text())
data={}
for platform,graph in [('android',args.android),('desktop',args.desktop)]:
    g=json.loads(graph.read_text())
    files={f['path']:f for f in g['files']}
    names=collections.defaultdict(list)
    for path in files:names[Path(path).name].append(path)
    # Every registered root must refer to one real file in the selected compiler's source inventory.
    outgoing=collections.defaultdict(set)
    for a,b in g['compiledEdges']+g['nativeIncludeEdges']+[e[:2] for e in g['jniSourceLinks']]:outgoing[a].add(b)
    for feature in features:
        roots=[]
        for name in feature[platform]:
            choices=([name] if name in files else []) if '/' in name else names[name]
            if len(choices)!=1:raise ValueError((platform,feature['id'],name,choices))
            roots.append(choices[0])
        reached=set(roots);queue=collections.deque(roots)
        while queue:
            for b in outgoing[queue.popleft()]:
                if b not in reached:reached.add(b);queue.append(b)
        feature[platform]={'roots':roots,'reachable':sorted(reached)}
    # Keep source identity attached to every displayed file.
    data[platform]={'files':files,'edges':g['compiledEdges'],'members':g['compiledMemberReferences'],'calls':g['compiledCalls'],
                    'jniSourceLinks':g['jniSourceLinks'],'unlinkedNativeMethods':g['unlinkedNativeMethods'],'nativeIncludes':g['nativeIncludeEdges'],'sourceOnly':g['sourceOnlyFiles'],'generated':g['generatedClasses']}
# Embed both compiled graphs in a portable HTML (not screenshots, not a runtime trace).
payload=json.dumps({'features':features,'platforms':data},ensure_ascii=False,separators=(',',':')).replace('</','<\\/')
out=args.out
out.mkdir(parents=True,exist_ok=True)
(out/'product-data.json').write_text(payload)
(out/'index.html').write_text('''<!doctype html><html lang="zh-Hant"><meta charset="utf-8"><title>Hearth · 產品與架構</title><style>
*{box-sizing:border-box}body{margin:0;background:#f5ead8;color:#292420;font:15px system-ui,sans-serif}header{padding:26px 30px;border-bottom:1px solid #d0c2ae;background:#fdf6ed}h1,h2{margin:0 0 12px}small,.muted{color:#786b5b}main{display:grid;grid-template-columns:260px 1fr;min-height:80vh}aside{border-right:1px solid #d0c2ae;padding:16px}section{padding:24px;min-width:0}button,input,select{font:inherit;border:1px solid #cbbda8;background:#fdf6ed;border-radius:10px;padding:9px;color:inherit}button{cursor:pointer}button.active{background:#e9c7ae;border-color:#9e563d}aside button{display:block;text-align:left;width:100%;margin:5px 0}#map{display:flex;flex-wrap:wrap;gap:12px}.node{border:1px solid #d0c2ae;border-radius:14px;padding:12px;min-width:170px;flex:1;background:#fff9f0}.node b{display:block}#graph{overflow:auto;border:1px solid #d0c2ae;border-radius:12px;background:#fff9f0;margin:15px 0}#files{display:grid;grid-template-columns:repeat(auto-fill,minmax(230px,1fr));gap:7px}#files button{word-break:break-all;text-align:left}pre{white-space:pre-wrap;word-break:break-word;font:12px ui-monospace,monospace}details{margin:12px 0}a{color:#8a432c}.bar{display:flex;gap:10px;flex-wrap:wrap;margin-bottom:14px}.panel{border:1px solid #d0c2ae;border-radius:15px;padding:16px;background:#fff9f0;margin:8px 0}.sample{font-size:17px;height:65px}.actions{color:#885139;word-spacing:10px}.nav{display:flex;justify-content:space-around;border-top:1px solid #d0c2ae;margin-top:12px;padding:8px}.preview{max-width:720px}.columns{display:flex;gap:10px}.columns>.panel{flex:1}@media(max-width:780px){main{grid-template-columns:1fr}aside{border-right:0;max-height:230px;overflow:auto}section{padding:14px}}
</style><header><h1>Hearth 產品驗收與實際架構</h1><div>功能入口 → 工作區 → 共用能力 → 平台適配器 → 已驗證資源</div><small>來源為已編譯 JVM 依賴、JNI 符號及原生 include。下方產品示意不是實機截圖。</small></header><main><aside><button id="home">產品形態</button><div id="nav"></div></aside><section id="content"></section></main><script>
const D='''+payload+''', $=id=>document.getElementById(id),esc=x=>String(x).replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c])), short=p=>p.split("/").pop();
let feature=null,platform="android",filter="",layer="all";
function select(f){feature=f;filter="";layer="all";render()}
function render(){
$("nav").innerHTML=D.features.map(f=>'<button data-id="'+f.id+'" class="'+(f===feature?'active':'')+'">'+esc(f.title)+'</button>').join("");
$("nav").querySelectorAll("button").forEach(b=>b.onclick=()=>select(D.features.find(f=>f.id===b.dataset.id)));
const box=$("content");if(!feature){box.innerHTML='<h2>現在的使用形態</h2><div class="bar"><button id="pa">Android</button><button id="pd">桌面</button></div><div class="preview"><div class="muted">結構預覽 · 真實控制元件位置，非畫面截圖</div><div '+(platform==="desktop"?'class="columns"':'')+'><div class="panel"><b>中文 ▾</b>　'+(platform==="android"?'↻':'')+'　×<div class="sample">你好，你想去哪裡？</div><div class="actions">麥克風　＋　朗讀　複製</div></div>'+ (platform==="android"?'<div class="panel">交換語言　·　翻譯偏好　·　其他模式</div>':'') +'<div class="panel"><b>English ▾</b>　×<div class="sample">Hello, where would you like to go?</div><div class="actions">麥克風　＋　朗讀　複製</div></div></div>'+(platform==="desktop"?'<div class="panel">Swap　·　Translate as I type</div>':'')+'<div class="nav"><b>翻譯</b><span>設定</span></div></div><h2 style="margin-top:28px">逐項功能</h2><div id="map">'+D.features.map(f=>'<div class="node"><button data-id="'+f.id+'">'+esc(f.title)+'</button><p>'+esc(f.action)+'</p></div>').join("")+'</div>';
$("pa").onclick=()=>{platform="android";render()};$("pd").onclick=()=>{platform="desktop";render()};box.querySelectorAll("[data-id]").forEach(b=>b.onclick=()=>select(D.features.find(f=>f.id===b.dataset.id)));return}
const g=D.platforms[platform], f=feature[platform], files=g.files, set=new Set(f.reachable);
const groups=[...new Set(f.reachable.map(p=>files[p].layer))].sort();
box.innerHTML='<h2>'+esc(feature.title)+'</h2><p>'+esc(feature.action)+'</p><div class="bar"><button id="pa">Android</button><button id="pd">桌面</button></div>'+(platform==="desktop"&&feature.desktopNote?'<p class="muted">'+esc(feature.desktopNote)+'</p>':'')+'<h3>主要程式碼入口</h3><div id="map">'+f.roots.map(p=>'<button class="node" data-path="'+esc(p)+'"><b>'+esc(short(p))+'</b><small>'+esc(files[p].layer)+'</small></button>').join("")+'</div><h3>實際層級依賴（JVM 與原生來源）</h3><div id="graph"></div><h3>全部可達來源檔（含 JNI 與原生 include）</h3><div class="bar"><input id="search" placeholder="搜尋檔名、套件、符號"><select id="layer"><option value="all">所有責任層</option>'+groups.map(x=>'<option>'+esc(x)+'</option>').join("")+'</select></div><div id="files"></div><div id="detail"></div>';
$("pa").onclick=()=>{platform="android";select(feature)};$("pd").onclick=()=>{platform="desktop";select(feature)};
box.querySelectorAll("[data-path]").forEach(b=>b.onclick=()=>detail(b.dataset.path));
const edgeMap=new Map();for(const [a,b] of [...g.edges,...g.jniSourceLinks,...g.nativeIncludes]){if(!set.has(a)||!set.has(b))continue;let x=files[a].layer,y=files[b].layer;if(x!==y){let k=JSON.stringify([x,y]);edgeMap.set(k,(edgeMap.get(k)||0)+1)}}
let pos=new Map(groups.map((x,i)=>[x,[18+i%3*280,20+Math.floor(i/3)*80]])),height=Math.ceil(groups.length/3)*80+30;
$("graph").innerHTML='<svg width="860" height="'+height+'" viewBox="0 0 860 '+height+'"><defs><marker id="arrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="6" markerHeight="6" orient="auto"><path d="M0 0L10 5L0 10z" fill="#9b634b"/></marker></defs>'+[...edgeMap].map(([k,n])=>{let [a,b]=JSON.parse(k),[x,y]=pos.get(a),[u,v]=pos.get(b);return '<path d="M'+(x+125)+' '+(y+48)+' Q'+(x+125)+' '+(v+65)+' '+(u+125)+' '+v+'" stroke="#9b634b" stroke-opacity=".35" fill="none" marker-end="url(#arrow)"><title>'+esc(a+' → '+b+' ('+n+')')+'</title></path>'}).join("")+groups.map(x=>{let [a,b]=pos.get(x);return '<g><rect x="'+a+'" y="'+b+'" width="250" height="48" rx="9" fill="#fff9f0" stroke="#cab89e"/><text x="'+(a+9)+'" y="'+(b+20)+'" font-size="12">'+esc(x)+'</text><text x="'+(a+9)+'" y="'+(b+36)+'" font-size="10">'+f.reachable.filter(p=>files[p].layer===x).length+' files</text></g>'}).join("")+'</svg>';
function detail(p){let row=files[p], links=[...g.edges,...g.jniSourceLinks,...g.nativeIncludes].filter(e=>e[0]===p), jni=g.jniSourceLinks.filter(e=>e[0]===p||e[1]===p),missing=g.unlinkedNativeMethods.filter(e=>e[0]===p), refs=g.members.filter(e=>e[0]===p), calls=g.calls.filter(e=>e[0]===p);
$("detail").innerHTML='<div class="panel"><h3>'+esc(short(p))+'</h3><pre>'+esc(p)+'\nSHA-256 '+esc(row.sha256)+'</pre><p>'+esc(row.symbols.join(" · "))+'</p><h4>直接依賴</h4>'+links.map(e=>'<button data-path="'+esc(e[1])+'">'+esc(short(e[1]))+'</button>').join(" ")+'<details><summary>編譯成員引用（'+refs.length+'）</summary><pre>'+esc(refs.map(e=>e[2]+"."+e[3]+" "+e[4]).join("\n"))+'</pre></details><details><summary>實際 JVM 呼叫位置（'+calls.length+'）</summary><pre>'+esc(calls.map(e=>e[2]+"."+e[3]+e[4]+" @"+e[5]+" → "+e[7]+"."+e[8]+e[9]).join("\n"))+'</pre></details><details><summary>JNI 原始碼連結（'+jni.length+'）</summary><pre>'+esc(jni.map(e=>e[2]+'.'+e[3]+e[4]+' → '+e[1]+':'+e[5]+' '+e[6]).join("\n"))+'</pre></details><details><summary>未解析的原生方法（'+missing.length+'）</summary><pre>'+esc(missing.map(e=>e[1]+'.'+e[2]+e[3]).join("\n"))+'</pre></details></div>';
$("detail").querySelectorAll("button").forEach(b=>b.onclick=()=>detail(b.dataset.path));$("detail").scrollIntoView({block:"nearest"});}
function list(){let q=$("search").value.toLowerCase(),l=$("layer").value;let paths=f.reachable.filter(p=>(l==="all"||files[p].layer===l)&&(p+" "+files[p].symbols.join(" ")).toLowerCase().includes(q));$("files").innerHTML=paths.map(p=>'<button data-path="'+esc(p)+'">'+esc(short(p))+'<br><small>'+esc(files[p].layer)+'</small></button>').join("");$("files").querySelectorAll("button").forEach(b=>b.onclick=()=>detail(b.dataset.path));}
$("search").oninput=list;$("layer").onchange=list;list()
}
$("home").onclick=()=>select(null);render();
</script></html>'''.replace("+'\nSHA-256 ", "+'\\nSHA-256 ").replace('.join("\n")','.join("\\n")'))
print('Product atlas:',len(features),'features; exact source roots and transitive references embedded.')
