#!/usr/bin/env python3
"""Verify a successful prepared Android build against its predecessor before release."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import zipfile

p = argparse.ArgumentParser(description=__doc__)
p.add_argument("--apk", type=Path, required=True)
p.add_argument("--previous", type=Path, required=True)
p.add_argument("--build-tools", type=Path, required=True)
p.add_argument("--build-log", type=Path, required=True)
p.add_argument("--out", type=Path, required=True)
p.add_argument("--commit", required=True)
p.add_argument("--version", type=int, required=True)
p.add_argument("--report", type=Path, action="append", default=[])
a = p.parse_args()

def sha(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def tool(name, *args):
    return subprocess.check_output([str(a.build_tools/name), *map(str,args)], text=True)

def identity(path):
    cert = tool("apksigner", "verify", "--print-certs", path)
    badging = tool("aapt", "dump", "badging", path)
    return {
        "signer_sha256": re.search(r"Signer #1 certificate SHA-256 digest: ([a-fA-F0-9]+)",cert).group(1),
        "package": re.search(r"package: name='([^']+)'",badging).group(1),
        "version": int(re.search(r"versionCode='(\d+)'",badging).group(1)),
    }, badging

assert re.fullmatch(r"[0-9a-f]{40}",a.commit)
assert "BUILD SUCCESSFUL" in a.build_log.read_text()
assert a.apk.stat().st_mtime >= a.build_log.stat().st_mtime-60
old, _ = identity(a.previous)
new, badges = identity(a.apk)
assert old["package"] == new["package"] == "com.sal7one.transiber.qa"
assert old["signer_sha256"] == new["signer_sha256"], "Update signing key mismatch"
assert old["version"] < new["version"] == a.version
assert "native-code: 'arm64-v8a'" in badges
assert "android.permission.INTERNET" in badges
assert "com.sal7one.transiber.downloads.DownloadService" in tool("aapt","dump","xmltree",a.apk,"AndroidManifest.xml")
with zipfile.ZipFile(a.apk) as z, zipfile.ZipFile(a.previous) as previous:
    assert not z.testzip()
    assert not any(n.startswith("assets/hearth-bundled/") for n in z.namelist())
    assert z.read("classes.dex") != previous.read("classes.dex")
    def native(archive):
        return {n:hashlib.sha256(archive.read(n)).hexdigest() for n in archive.namelist() if n.startswith("lib/") and n.endswith(".so")}
    libs = native(z)
    assert libs == native(previous), "Native payload changed; validate a new native build separately"
a.out.mkdir(parents=True, exist_ok=True)
dest = a.out/"Hearth-Offline-Android-arm64.apk"
if dest.resolve() != a.apk.resolve():
    assert shutil.disk_usage(a.out).free >= a.apk.stat().st_size + 250*1024*1024
    shutil.copyfile(a.apk, dest)
digest = sha(dest)
(a.out/"SHA256SUMS-Android.txt").write_text(digest+"  "+dest.name+"\n")
result = {"commit":a.commit,"apk":str(dest),"sha256":digest,"size":dest.stat().st_size,"identity":new,
          "previous_apk_sha256":sha(a.previous),"native_sha256":libs,
          "validation":["Gradle packaging","APK signature","same package and signer","higher versionCode","ARM64","download service and network permission","fresh DEX","unchanged verified native libraries"],
          "not_run":["physical Android device test","full lint-vital"],
          "reports":{r.name:json.loads(r.read_text()) for r in a.report}}
(a.out/"BUILD-PROVENANCE-Android.json").write_text(json.dumps(result,indent=2,ensure_ascii=False))
print(json.dumps({k:result[k] for k in ("commit","sha256","size","identity")}),flush=True)
