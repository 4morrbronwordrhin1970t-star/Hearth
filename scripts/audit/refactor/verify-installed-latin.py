import argparse, hashlib, json, time
from pathlib import Path
import ctranslate2 as ct
import sentencepiece as sp
p=argparse.ArgumentParser(); p.add_argument("work", type=Path); p.add_argument("output", type=Path); args=p.parse_args(); work=args.work
cases=[
 ("ct2-local-opus-latin-en-int8","la-en",["Salve, amice.","Amo linguam Latinam.","Roma in Italia est.","Veni, vidi, vici.","Aqua est necessaria vitae."],False),
 ("ct2-local-opus-en-latin-int8","en-la",["Hello, my friend.","I love Latin.","Rome is in Italy.","I came, I saw, I conquered.","We read books.","The sun shines.","Water is necessary for life."],True)
]
out={"runtime":ct.__version__,"scope":"Actual ZIP weights staged by production Kotlin code, actual Kotlin-derived English-to-Latin tokenizer, Python CTranslate2 CPU host (not Android native)","compute_type":"float32","models":[]}
for mid,direction,texts,tagged in cases:
 p=work/mid
 src=sp.SentencePieceProcessor(model_file=str(work/"derived-source.spm" if tagged else p/"src.spm.model"))
 tgt=sp.SentencePieceProcessor(model_file=str(p/"tgt.spm.model"))
 engine=ct.Translator(str(p),device="cpu",compute_type="float32",intra_threads=2,inter_threads=1)
 results=[]
 for text in texts:
  inp=(">>lat_Latn<< "+text) if tagged else text
  tokens=src.encode(inp,out_type=str)+["</s>"]
  if tagged: assert tokens[0]==">>lat_Latn<<"
  start=time.monotonic()
  pred=engine.translate_batch([tokens],beam_size=1,max_input_length=0,max_decoding_length=384,disable_unk=True)[0].hypotheses[0]
  result=tgt.decode(pred)
  assert result.strip()
  results.append({"input":text,"output":result,"seconds":round(time.monotonic()-start,3)})
  print(direction,text,"=>",result,flush=True)
 out["models"].append({"id":mid,"direction":direction,"model_sha256":hashlib.file_digest((p/"model.bin").open("rb"),"sha256").hexdigest(),"results":results})
 del engine
args.output.write_text(json.dumps(out,ensure_ascii=False,indent=2)+"\n")
