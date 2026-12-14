import gzip,io,json,tempfile,unittest
from pathlib import Path
from unittest.mock import patch
from fetch_zh_lexicons import fetch_gzip

class TransferTests(unittest.TestCase):
    def setUp(self):
        folder=tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.path=Path(folder.name)/"fixture.jsonl.gz"
        self.part=self.path.with_suffix(".part")
        self.marker=self.path.with_suffix(".http.json")
        self.url="https://example.invalid/data"
        self.data=gzip.compress(b'{"word":"casa"}\n')
        self.marker.write_text(json.dumps(dict(url=self.url,etag='"one"',total=len(self.data))))
        self.part.write_bytes(self.data[:10])

    def response(self,start=10,etag='"one"'):
        stream=io.BytesIO(self.data[start:])
        stream.status=206
        stream.headers={"ETag":etag,"Content-Encoding":"gzip",
                        "Content-Range":f"bytes {start}-{len(self.data)-1}/{len(self.data)}"}
        return stream

    def test_resume(self):
        with patch("urllib.request.urlopen",return_value=self.response()) as get:
            self.assertEqual(fetch_gzip(self.url,self.path,1),self.path)
            self.assertEqual(get.call_args.args[0].get_header("If-range"),'"one"')
        self.assertEqual(self.path.read_bytes(),self.data)
        self.assertFalse(self.part.exists())

    def test_changed_etag_or_offset(self):
        for reply in [self.response(etag='"two"'),self.response(start=9)]:
            with patch("urllib.request.urlopen",return_value=reply),self.assertRaises(ValueError):
                fetch_gzip(self.url,self.path,1)
            self.assertEqual(self.part.read_bytes(),self.data[:10])

    def test_source_identity_and_length(self):
        with patch("urllib.request.urlopen") as get:
            with self.assertRaises(ValueError):fetch_gzip(self.url+"2",self.path,1)
            self.part.write_bytes(self.data+b'!')
            with self.assertRaises(ValueError):fetch_gzip(self.url,self.path,1)
            get.assert_not_called()

    def test_resume_after_last_write_checks_crc(self):
        with patch("urllib.request.urlopen") as get:
            self.part.write_bytes(self.data[:-8]+bytes(8))
            with self.assertRaises(gzip.BadGzipFile):fetch_gzip(self.url,self.path,1)
            self.assertFalse(self.path.exists())
            self.part.write_bytes(self.data)
            self.assertEqual(fetch_gzip(self.url,self.path,1),self.path)
            get.assert_not_called()
