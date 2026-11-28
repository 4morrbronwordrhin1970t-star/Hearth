#!/usr/bin/env python3
"""Build-time only: reuse previously published assets and publisher-pinned catalog files.
No network access is added to the installed Android app.
"""
import argparse, hashlib, pathlib, urllib.request, shutil, tempfile, zipfile, stat, time
from concurrent.futures import ThreadPoolExecutor

parser=argparse.ArgumentParser()
parser.add_argument("platform",choices=("android","windows"))
args=parser.parse_args()
root=pathlib.Path("app/src/foss/assets/hearth-bundled" if args.platform=="android" else "desktopApp/packaging/bundled/windows/hearth-bundled")
root.mkdir(parents=True,exist_ok=True)
release="https://github.com/4morrbronwordrhin1970t-star/Hearth/releases/download/offline-workspace-6/"
base="https://huggingface.co/ggerganov/whisper.cpp/resolve/5359861c739e955e79d9a303bcbc70fb988958b1/"
pins=[
 ("starter.zip", release+"Hearth-Starter-Models.zip",413415554,"d555db07616520f82be5a89cac08eb2bb2e64cc154ddf73d259a55a827e594d0"),
 ("ggml-base-q5_1.bin",base+"ggml-base-q5_1.bin",59707625,"422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898")
]
if args.platform=="android":
 for ident,repo,rev,size,sha in [
    ("ocr-detector","PP-OCRv5_mobile_det_onnx","e6f4fa85f00e168c862bc462aebca69eef9b3d3d",4826518,"a431985659dc921974177a95adcfbb90fd9e51989a5e04d70d0b75f597b6e61d"),
    ("ocr-latin","latin_PP-OCRv5_mobile_rec_onnx","89d3a50e2c27e2e7cceeab0e944c25c807d5db4f",8042023,"7888113072263cb471b93f66dd5e2ad70548dc526fa1ace760d0d973dd121498"),
    ("ocr-cjk","PP-OCRv5_mobile_rec_onnx","ed152b8b495f84de93cda5709d768548a9127622",16534782,"da72dc72ca4dc220df0dfde68c1dedc31c58d3e76a25871122e5056227d50092"),
    ("ocr-arabic","arabic_PP-OCRv5_mobile_rec_onnx","14aaedcd75825982689ecf5cd64ab33ee083215a",7998947,"799113ebf267fbe742deb99eb36e8d42c9ddc5291ceacf92add41b4d52a59110"),
    ("ocr-cyrillic","eslav_PP-OCRv5_mobile_rec_onnx","9a32171fc5718746875e1a261818884517975013",7887627,"b3018ef2b09a0250b6e0c8e871c927098363e5fd4df890cc68e8358eb0aaf1bd")
 ]:
    pins.append(("ocr/"+ident+".onnx",f"https://huggingface.co/PaddlePaddle/{repo}/resolve/{rev}/inference.onnx",size,sha))
 pins.append(("espeak-android.apk","https://f-droid.org/repo/com.reecedunn.espeak_22.apk",None,"0a7822fec54d7f7ae759ffedc9afeaa77f809587b171fb2101998787821ec790"))
else:
 pins.extend([
    ("tesseract.zip",release+"tesseract.zip",51387384,"033406f85ea788e01e4b6920135c87974d3ebdace16295e44670c0ee3e011105"),
    ("espeak-ng.zip",release+"espeak-ng.zip",41357240,"1093f12774793cb4537b208fa5b093e42c3831380319633cc7b67e06b1ea329b")
 ])
def fetch(record):
 name,url,size,sha=record;dest=root/name;dest.parent.mkdir(parents=True,exist_ok=True)
 if dest.exists():
    with dest.open("rb") as f:
       if hashlib.file_digest(f,"sha256").hexdigest()==sha:return
 temp=dest.with_suffix(dest.suffix+".part")
 for attempt in range(3):
    try:
       n=0;h=hashlib.sha256()
       with urllib.request.urlopen(urllib.request.Request(url,headers={"User-Agent":"Hearth-bundled-models"}),timeout=120) as src,temp.open("wb") as dst:
          while chunk:=src.read(1024*1024):
             n+=len(chunk)
             if n>(size if size is not None else 20*1024**2):raise ValueError("Download exceeds pin")
             h.update(chunk);dst.write(chunk)
       if h.hexdigest()!=sha or (size is not None and n!=size):raise ValueError("Pinned content mismatch: "+name)
       temp.replace(dest);print("included",name,n,flush=True);return
    except (OSError,urllib.error.URLError) as error:
       print("retry",name,attempt+1,type(error).__name__,flush=True);time.sleep(2)
    finally:temp.unlink(missing_ok=True)
 raise RuntimeError("Cannot fetch "+name)

with ThreadPoolExecutor(max_workers=4) as pool:list(pool.map(fetch,pins))
if args.platform=="windows":
 for name in ("tesseract","espeak-ng"):
    archive=root/(name+".zip")
    out=root/name
    with zipfile.ZipFile(archive) as z:
       manifests=[item for item in z.infolist() if pathlib.PurePosixPath(item.filename).name=="hearth-plugin.json"]
       if len(manifests)!=1:raise ValueError("Expected one provider manifest")
       prefix=pathlib.PurePosixPath(manifests[0].filename).parent
       if sum(item.file_size for item in z.infolist())>512*1024**2:raise ValueError("Provider archive exceeds bound")
       for item in z.infolist():
          path=pathlib.PurePosixPath(item.filename)
          if path.is_absolute() or ".." in path.parts or "\\" in item.filename or stat.S_ISLNK(item.external_attr>>16):raise ValueError("Unsafe provider path")
          if item.is_dir():continue
          relative=path.relative_to(prefix)
          if ":" in str(relative):raise ValueError("Unsafe Windows provider path")
          target=out.joinpath(*relative.parts)
          target.parent.mkdir(parents=True,exist_ok=True)
          with z.open(item) as src,target.open("wb") as dst:shutil.copyfileobj(src,dst)
    manifest=out/"hearth-plugin.json"
    (root/(name+".manifest.sha256")).write_text(hashlib.sha256(manifest.read_bytes()).hexdigest()+"\n",encoding="ascii")
    archive.unlink()
print("Bundled assets prepared:",root,flush=True)
