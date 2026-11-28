#!/usr/bin/env python3
"""Exercise the real Windows adapter executable with protocol v1 JSON, no mock."""
import argparse,json,pathlib,subprocess,tempfile
p=argparse.ArgumentParser()
p.add_argument("exe",type=pathlib.Path);p.add_argument("--espeak",action="store_true")
a=p.parse_args();exe=a.exe.resolve(strict=True)
with tempfile.TemporaryDirectory() as tmp:
    root=pathlib.Path(tmp);req=root/"request.json";res=root/"response.json";out=root/"output.bin"
    def run(op,text="",source="",target="",inp="",file=False):
        req.write_text(json.dumps(dict(schemaVersion=1,operation=op,source=source,target=target,text=text)),encoding="utf-8")
        res.unlink(missing_ok=True);out.unlink(missing_ok=True)
        subprocess.run([str(exe),"--request",str(req),"--response",str(res),"--input",str(inp),"--output",str(out) if file else ""],cwd=exe.parent,check=True,timeout=180)
        data=json.loads(res.read_text(encoding="utf-8"));assert data["ok"],data
        assert data["file"]==file,data
        return data
    if a.espeak:
        run("speak","Salve, amice!","", "la",file=True)
        wav=out.read_bytes();assert wav[:4]==b"RIFF" and wav[8:12]==b"WAVE" and len(wav)>44
        print("PASS real eSpeak NG Latin WAV",len(wav),"bytes")
    else:
        assert run("latin-glossary","salve","la","en")["text"]=="hello"
        run("save-text","Salve, amice!",file=True);assert out.read_text()=="Salve, amice!"
        source=root/"input.txt";source.write_bytes(out.read_bytes())
        assert run("inspect-file",inp=source)["text"]=="13 bytes"
        print("PASS Windows provider text, file input and file output")
