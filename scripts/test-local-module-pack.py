#!/usr/bin/env python3
"""Tests only ZIP import integrity, NOT inference. Fixture bytes are not real model weights."""
import tempfile
import unittest
from pathlib import Path
import subprocess
import sys
import zipfile
import json
import hashlib
import importlib.util

tool=Path(__file__).with_name("pack-local-module.py")
spec=importlib.util.spec_from_file_location("pack",tool)
pack=importlib.util.module_from_spec(spec)
spec.loader.exec_module(pack)

class LocalModulePackTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        self.root=Path(self.tmp.name)
        self.model=self.root/"fixture"
        self.model.mkdir()
        for name in ("model.bin","config.json","source.spm","target.spm","shared_vocabulary.json"):
            (self.model/name).write_bytes(("TEST ONLY "+name).encode())
        self.package=self.root/"module.zip"
        subprocess.run([sys.executable,str(tool),"create",str(self.model),str(self.package),
                        "--id","ct2-local-test-latin","--label","Fixture, not real Latin weights",
                        "--source","la","fr","x-example","--target","en","--license","Apache-2.0",
                        "--origin","https://example.invalid/fixture"],check=True,capture_output=True)
    def tearDown(self):
        self.tmp.cleanup()
    def mutate(self,change):
        out=self.root/"bad.zip"
        with zipfile.ZipFile(self.package) as original,zipfile.ZipFile(out,"w") as new:
            items={n:original.read(n) for n in original.namelist()}
            change(items)
            for n,b in items.items():new.writestr(n,b)
        return out
    def test_new_language_and_aliases(self):
        m=pack.verify(self.package)
        self.assertIn("la",m["sources"])
        self.assertIn("x-example",m["sources"])
        self.assertEqual(m["targets"],["en"])
        self.assertIn("src.spm.model",{f["name"] for f in m["files"]})
    def test_tampered_weights(self):
        with self.assertRaises(AssertionError):
            pack.verify(self.mutate(lambda items:items.__setitem__("model.bin",b"bad")))
    def test_path_traversal(self):
        with self.assertRaises(AssertionError):
            pack.verify(self.mutate(lambda items:items.__setitem__("../evil",b"bad")))
    def test_missing_component(self):
        with self.assertRaises(AssertionError):
            pack.verify(self.mutate(lambda items:items.pop("config.json")))
    def test_adapter_not_supported(self):
        def update(items):
            m=json.loads(items[pack.MANIFEST]);m["adapter"]="arbitrary-executable"
            items[pack.MANIFEST]=json.dumps(m).encode()
        with self.assertRaises(AssertionError):
            pack.verify(self.mutate(update))
    def test_duplicate_direction_rejected(self):
        def update(items):
            m=json.loads(items[pack.MANIFEST]);m["targets"]=["la"]
            items[pack.MANIFEST]=json.dumps(m).encode()
        with self.assertRaises(AssertionError):
            pack.verify(self.mutate(update))
if __name__=="__main__":
    unittest.main(verbosity=2)
