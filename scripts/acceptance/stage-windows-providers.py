#!/usr/bin/env python3
"""Stage portable open-source Windows CLI provider folders from MSYS2-signed packages.
Run on a disposable UCRT64 GitHub runner. No engine is taken from an arbitrary PATH.
Exact installed package versions and source references accompany the output.
"""
import argparse,json,os,pathlib,re,shutil,subprocess,sys,hashlib
p=argparse.ArgumentParser();p.add_argument("root",type=pathlib.Path);p.add_argument("ucrt",type=pathlib.Path);a=p.parse_args()
root=a.root.resolve();prefix=a.ucrt.resolve();bin=prefix/"bin";share=prefix/"share"
repo=pathlib.Path(__file__).resolve().parents[2];profiles=repo/"examples/offline-extension/profiles"
wrapper=root/"cli/hearth-cli-adapter.exe";assert wrapper.is_file()
objdump=bin/"objdump.exe";assert objdump.is_file()
# PE imports are inspected recursively. System DLLs stay system-provided.
lookup={f.name.lower():f for f in bin.glob("*.dll")}
def closure(exe):
 seen={};queue=[exe]
 while queue:
  path=queue.pop()
  if path.name.lower() in seen:continue
  seen[path.name.lower()]=path
  info=subprocess.check_output([str(objdump),"-p",str(path)],text=True,encoding="utf-8",errors="replace")
  for dep in re.findall(r"DLL Name:\s*(\S+)",info,re.I):
   if dep.lower() in lookup:queue.append(lookup[dep.lower()])
   elif not (pathlib.Path(os.environ["SystemRoot"])/"System32"/dep).exists() and not dep.lower().startswith(("api-ms-win-","ext-ms-win-")):raise RuntimeError("Missing imported DLL "+dep)
 return list(seen.values())
for name,exeName in [("tesseract","tesseract.exe"),("espeak-ng","espeak-ng.exe"),("whisper","whisper-cli.exe")]:
 dest=root/name;dest.mkdir(exist_ok=False)
 shutil.copy2(wrapper,dest/wrapper.name)
 exe=bin/exeName;assert exe.is_file(),exe
 runtime_files=closure(exe)
 if name=="whisper":
  for dll in sorted(bin.glob("*ggml*.dll")):
   runtime_files+=closure(dll)
 for path in {p.name.lower():p for p in runtime_files}.values():shutil.copy2(path,dest/path.name)
 if name=="tesseract":
  data=share/"tessdata";assert data.is_dir(),data
  (dest/"tessdata").mkdir()
  for lang in ("eng","lat","fra","chi_sim","kor"):shutil.copy2(data/(lang+".traineddata"),dest/"tessdata"/(lang+".traineddata"))
 if name=="espeak-ng":
  data=next((x for x in (share/"espeak-ng-data",bin/"espeak-ng-data",prefix/"espeak-ng-data") if x.is_dir()),None)
  assert data is not None,"Missing eSpeak data"
  shutil.copytree(data,dest/"espeak-ng-data")
 if name=="whisper":
  shutil.copy2(root/"ggml-tiny.en-q5_1.bin",dest/"model.bin")
 # Package names, versions, and corresponding source recipe locations from the official package manager.
 receipt=(root/"msys2-packages.txt").read_text(encoding="utf-8")
 (dest/"MSYS2-PACKAGES.txt").write_text(receipt,encoding="utf-8")
 (dest/"SOURCE.txt").write_text("Built from signed MSYS2 UCRT64 packages. Exact installed versions are in MSYS2-PACKAGES.txt. Package source metadata and corresponding source archives: https://packages.msys2.org/ and https://mirror.msys2.org/mingw/sources/ .\nHearth wrapper source: https://github.com/4morrbronwordrhin1970t-star/Hearth/tree/hearth-local-modules/examples/offline-extension/windows .\nWhisper model source: https://huggingface.co/ggerganov/whisper.cpp/tree/5359861c739e955e79d9a303bcbc70fb988958b1 (MIT).\n",encoding="utf-8")
 licenses=share/"licenses"
 if licenses.is_dir():
  # Include source package license notices for this toolchain; no executables from this directory.
  shutil.copytree(licenses,dest/"licenses",dirs_exist_ok=True)
  for f in (dest/"licenses").rglob("*"):
   if f.is_file() and f.stat().st_size==0:f.unlink()
 profile=json.loads((profiles/name/"cli-profile.json").read_text())
 desc=json.loads((profiles/name/"descriptor.json").read_text())
 if name=="whisper":
  # This particular fixture contains the English-only tiny model. Do not advertise other languages.
  desc["operations"][0]["sources"]=["en"]
  profile["operations"]["transcribe"]["args"]+=["-ng","-t","2"]
 if name=="tesseract":profile["operations"]["ocr"]["args"]+=["--psm","7"]
 (dest/"cli-profile.json").write_text(json.dumps(profile,indent=2),encoding="utf-8")
 descriptor=root/(name+"-descriptor.json");descriptor.write_text(json.dumps(desc),encoding="utf-8")
 subprocess.run([sys.executable,str(repo/"scripts/pin-offline-extension.py"),str(dest),str(descriptor),"--entrypoint",wrapper.name],check=True)
 print("Staged provider",name,flush=True)
