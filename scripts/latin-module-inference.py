#!/usr/bin/env python3
"""Real host inference with the same tokenization and decode settings as CT2 mode 0."""
import argparse
import json
import time
from pathlib import Path
import ctranslate2 as ct
import sentencepiece as sp

p=argparse.ArgumentParser()
p.add_argument("model",type=Path)
args=p.parse_args()
root=args.model
source=root/"src.spm.model"
target=root/"tgt.spm.model"
if not source.exists():source=root/"source.spm"
if not target.exists():target=root/"target.spm"
src=sp.SentencePieceProcessor(model_file=str(source))
tgt=sp.SentencePieceProcessor(model_file=str(target))
engine=ct.Translator(str(root),device="cpu",compute_type="float32",intra_threads=2,inter_threads=1)
cases=["Salve, amice.","Amo linguam Latinam.","Roma in Italia est.","Veni, vidi, vici.","Aqua est necessaria vitae.","Omnes homines liberi et aequales dignitate atque iuribus nascuntur."]
results=[]
for text in cases:
    start=time.monotonic()
    tokens=src.encode(text,out_type=str)+["</s>"]
    result=engine.translate_batch([tokens],beam_size=1,max_input_length=0,max_decoding_length=384,disable_unk=True)[0].hypotheses[0]
    translated=tgt.decode(result)
    if not translated.strip():raise RuntimeError("Empty translation")
    results.append(dict(source=text,translation=translated,seconds=round(time.monotonic()-start,3)))
print(json.dumps({"runtime":ct.__version__,"compute_type":"float32","results":results},ensure_ascii=False,indent=2))
