#!/usr/bin/env python3
"""Fail safely before trying to build on a small server; no file or system changes."""
from pathlib import Path
import argparse
import os
import platform
import shutil
import sys

p=argparse.ArgumentParser(description=__doc__)
p.add_argument("target",choices=["android","windows"])
p.add_argument("--sdk",default=os.environ.get("ANDROID_SDK_ROOT",os.environ.get("ANDROID_HOME","")))
args=p.parse_args()
root=Path(__file__).resolve().parent.parent
errors=[]
free=shutil.disk_usage(root).free
print(f"Available project filesystem: {free:,} bytes ({free/1024**3:.2f} GiB)")
if args.target=="android":
    sdk=Path(args.sdk) if args.sdk else None
    ndk=sdk/"ndk/27.0.12077973" if sdk else None
    # Measured by reading every uncompressed-size record in the official
    # r27 Linux ZIP central directory (9,277 entries).
    ndk_bytes=2_053_747_538
    if ndk is None or not (ndk/"source.properties").is_file():
        errors.append("Missing Android NDK r27 (27.0.12077973)")
        if free < ndk_bytes:
            errors.append(f"NDK alone expands to {ndk_bytes:,} bytes, larger than the entire free filesystem")
    if sdk is None or not (sdk/"platforms/android-36/android.jar").is_file():
        errors.append("Missing Android SDK platform 36")
    if sdk is None or not (sdk/"cmake/3.22.1").is_dir():
        errors.append("Missing Android SDK CMake 3.22.1")
    if sdk is None or not (sdk/"build-tools/36.0.0").is_dir():
        errors.append("Missing Android build-tools 36.0.0")
elif platform.system()!="Windows":
    errors.append("The upstream Windows installer and native DLL build require a Windows host; Linux cross-building is not implemented by upstream")
for executable in ("java","javac"):
    if shutil.which(executable) is None:errors.append(f"Missing {executable} from a full JDK")
if args.target=="windows":
    for executable in ("jpackage","cmake","ctest"):
        if shutil.which(executable) is None:errors.append(f"Missing {executable}")
if not (root/"app/build.gradle.kts").is_file() or not (root/"common-jni/src/main/cpp/CMakeLists.txt").is_file():
    errors.append("Incomplete sparse source checkout; materialize the full required source tree")
if errors:
    for e in errors: print("BLOCKED:",e)
    sys.exit(1)
print("Basic prerequisites present. Full Gradle dependency/native build and device tests still required.")
