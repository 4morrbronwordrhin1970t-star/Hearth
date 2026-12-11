#!/usr/bin/env python3
"""Run real pinned UDPipe weights using the upstream Python binding (host test)."""
import hashlib,json,pathlib,sys
from ufal.udpipe import Model,Pipeline,ProcessingError
root=pathlib.Path(sys.argv[1])
samples={'en':'The children are running.','zh':'我正在學習中文。','fr':'Les chevaux courent.','it':'I bambini stanno correndo.','es':'Los niños están corriendo.','pt':'As crianças estão correndo.','de':'Die Kinder laufen.','ro':'Copiii aleargă.','ca':'Els nens corren.','la':'Puella librum legit. Amamus linguam Latinam.'}
manifest=[]
for m in sorted(root.glob('*.manifest.json')):
    r=json.loads(m.read_text());code=r['language'];p=root/r['filename']
    with p.open('rb') as f:assert p.stat().st_size==r['bytes'] and hashlib.file_digest(f,'sha256').hexdigest()==r['sha256']
    model=Model.load(str(p));assert model,code
    parser=Pipeline(model,'tokenize',Pipeline.DEFAULT,Pipeline.DEFAULT,'conllu')
    err=ProcessingError();output=parser.process(samples[code],err);assert not err.occurred(),err.message
    assert '\troot\t' in output,(code,output)
    (root/(code+'-sample.conllu')).write_text(output)
    rows=[dict(zip(('id','form','lemma','upos','xpos','features','head','relation','deps','misc'),line.split('\t'))) for line in output.splitlines() if line and not line.startswith('#') and line.split('\t')[0].isdigit()]
    print(code,[(x['form'],x['lemma'],x['upos'],x['relation']) for x in rows],flush=True)
    manifest.append({'model':r,'sample':samples[code],'tokens':rows})
assert {r['model']['language'] for r in manifest}==set(samples)
(root/'verified-syntax-models.json').write_text(json.dumps(manifest,ensure_ascii=False,indent=2)+'\n')
print("REAL MODEL INFERENCE PASSED",len(manifest))
