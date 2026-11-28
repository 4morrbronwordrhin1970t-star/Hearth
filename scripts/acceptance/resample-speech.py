#!/usr/bin/env python3
"""Convert PCM16 WAV test speech to 16kHz mono, without external tools."""
import argparse, array, sys, wave
from pathlib import Path
p=argparse.ArgumentParser()
p.add_argument("source",type=Path); p.add_argument("target",type=Path)
a=p.parse_args()
with wave.open(str(a.source),"rb") as w:
    rate=w.getframerate(); channels=w.getnchannels()
    if w.getsampwidth()!=2 or channels not in (1,2) or not 8000<=rate<=96000 or w.getnframes()>rate*120:
        raise ValueError("Expected bounded PCM16 mono/stereo WAV")
    samples=array.array("h",w.readframes(w.getnframes()))
if sys.byteorder!="little": samples.byteswap()
if channels==2: samples=array.array("h",((samples[i]+samples[i+1])//2 for i in range(0,len(samples),2)))
if len(samples)<2: raise ValueError("Empty speech sample")
out=array.array("h")
for n in range((len(samples)-1)*16000//rate+1):
    i,f=divmod(n*rate,16000)
    v=(samples[i]*(16000-f)+samples[min(i+1,len(samples)-1)]*f)//16000
    out.append(v)
if sys.byteorder!="little": out.byteswap()
if a.target.suffix.lower()==".wav":
    with wave.open(str(a.target),"wb") as w:
        w.setparams((1,2,16000,0,"NONE","not compressed")); w.writeframes(out.tobytes())
else: a.target.write_bytes(out.tobytes())
print("Prepared",len(out),"PCM16 samples at 16000 Hz",flush=True)
