#!/usr/bin/env python3
"""Fetch only exact public, publisher-pinned test fixtures. Tests consume local files."""
import argparse, hashlib, pathlib, urllib.request, time, json, shutil, zipfile, concurrent.futures, os
p=argparse.ArgumentParser()
p.add_argument("root",type=pathlib.Path)
p.add_argument("--platform",choices=["android","windows"],required=True)
a=p.parse_args(); root=a.root.resolve();root.mkdir(parents=True,exist_ok=True)
files=[
("opus-latin-en.zip","https://github.com/4morrbronwordrhin1970t-star/Hearth/releases/download/offline-modules-preview-1/opus-latin-en.zip",64155807,"235b8223a4d7d028f8a44524f24c9118ae31993a011dc557138290ae15cc6098"),
("ggml-tiny.en-q5_1.bin","https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/ggml-tiny.en-q5_1.bin",32166155,"c77c5766f1cef09b6b7d47f21b546cbddd4157886b3b5d6d4f709e91e66c7c2b"),
]
if a.platform=="android":
 files += [
 ("ocr-detector.onnx","https://huggingface.co/PaddlePaddle/PP-OCRv5_mobile_det_onnx/resolve/e6f4fa85f00e168c862bc462aebca69eef9b3d3d/inference.onnx",4826518,"a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d"),
 ("ocr-latin.onnx","https://huggingface.co/PaddlePaddle/latin_PP-OCRv5_mobile_rec_onnx/resolve/89d3a50e2c27e2e7cceeab0e944c25c807d5db4f/inference.onnx",8042023,"7888113072263cb471b93f66dd5e2ad70548dc526fa1ace760d0d973dd121498"),
 ("espeak-android.apk","https://f-droid.org/repo/com.reecedunn.espeak_22.apk",20*1024**2,"0a7822fec54d7f7ae759ffedc9afeaa77f809587b171fb2101998787821ec790"),
 ]
else:
 base="https://huggingface.co/solavr/small100-ctranslate2-int8/resolve/3c5af8e17d5c4f35bda849b7ffceaa1dfc62eb84/"
 for name,size,sha in [
 ("model.bin",338727246,"24e8b51720b7267cfd8faacedce50128bf11c4327f039632a494deb5e1c421f6"),
 ("config.json",233,"72901fbd8abd89fb5cf4a388f26fc681f5c4c58a1e1a88b30b879f107270e7ee"),
 ("sentencepiece.bpe.model",2423393,"d8f7c76ed2a5e0822be39f0a4f95a55eb19c78f4593ce609e2edbc2aea4d380a"),
 ("shared_vocabulary.json",2924622,"18916ac68f9ac8fbd5250ca603dcb3861aac8672924d93a8dadc82eb3147f941")]:
  files.append(("small100/"+name,base+name,size,sha))
def fetch(record):
 name,url,bound,sha=record;dest=root/name;dest.parent.mkdir(parents=True,exist_ok=True)
 if dest.is_file():
  with dest.open("rb") as f:
   if hashlib.file_digest(f,"sha256").hexdigest()==sha:return
 temp=dest.with_suffix(dest.suffix+".part")
 for attempt in range(3):
  try:
   count=0;h=hashlib.sha256()
   request=urllib.request.Request(url,headers={"User-Agent":"Hearth-offline-acceptance"})
   with urllib.request.urlopen(request,timeout=90) as src,temp.open("wb") as dst:
    while block:=src.read(1024*1024):
     count+=len(block)
     if count>bound:raise ValueError("Download exceeds pinned bound")
     h.update(block);dst.write(block)
   if h.hexdigest()!=sha or (not name.endswith(".apk") and count!=bound):
    raise ValueError("Publisher digest/length mismatch: "+name)
   os.replace(temp,dest)
   print("verified",name,count,sha,flush=True);return
  except (OSError,urllib.error.URLError) as e:
   print("network retry",name,attempt+1,type(e).__name__,flush=True);time.sleep(2)
  finally:temp.unlink(missing_ok=True)
 raise RuntimeError("Fixture download failed: "+name)
with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:list(pool.map(fetch,files))
if a.platform=="windows":
 # Standard upstream v1 CT2 archive, importable on Android ARM64; unzip and select model folder on Windows.
 with zipfile.ZipFile(root/"small100-int8.zip","w",compression=zipfile.ZIP_DEFLATED,compresslevel=3) as z:
  z.writestr("hearth-translation.json",json.dumps({"schemaVersion":1,"modelId":"ct2-small100-int8"}))
  for path in sorted((root/"small100").iterdir()):z.write(path,path.name)
 print("Verified multilingual model archive created",flush=True)
