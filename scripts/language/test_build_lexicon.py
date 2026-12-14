from contextlib import closing
import io,json,sqlite3,tempfile,unittest
from pathlib import Path
from build_lexicon import build,normalize
class LexiconTest(unittest.TestCase):
    def test_multiple_senses_forms_spelling_provenance(self):
        entries=[
          {"lang_code":"fr","word":"avocat","pos":"noun","senses":[{"glosses":["lawyer"]},{"glosses":["avocado"]}]},
          {"lang_code":"fr","word":"cheval","pos":"noun","senses":[{"glosses":["horse"]}],"forms":[{"form":"chevaux","tags":["plural"]}]},
          {"lang_code":"fr","word":"receive","pos":"verb","senses":[{"glosses":["test fixture only"]}]}
        ]
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/"test.sqlite"
            stream=io.StringIO("\n".join(map(json.dumps,entries+[entries[0]])))
            self.assertEqual(build(stream,p,"fr","fixture","1","fixture","en"),3)
            with closing(sqlite3.connect(p)) as db:
                payload=json.loads(db.execute("SELECT payload FROM entry WHERE normalized='avocat'").fetchone()[0])
                self.assertEqual(len(payload["senses"]),2)
                self.assertEqual(db.execute("SELECT e.word,f.tags FROM form f JOIN entry e ON e.id=f.entry_id WHERE f.normalized='chevaux'").fetchone(),("cheval",'["plural"]'))
                self.assertEqual(db.execute("SELECT word FROM deletion WHERE signature='recive'").fetchone(),("receive",))
                self.assertEqual(db.execute("SELECT value FROM metadata WHERE key='source'").fetchone(),("fixture",))
    def test_source_etymologies(self):
        row=dict(lang_code="es",word="test",pos="noun",senses=[{"glosses":["fixture"]}],
                 etymology_text="one",etymology_texts=["one","two",None," ","three"])
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/"test.sqlite"
            build([json.dumps(row)],p,"es","fixture","1","fixture","zh")
            with closing(sqlite3.connect(p)) as db:
                payload=json.loads(db.execute("SELECT payload FROM entry").fetchone()[0])
                self.assertEqual(payload["etymology_text"],"one\ntwo\nthree")
    def test_canonical_owner(self):
        forms=[{"form":"run","tags":["canonical"]},{"form":"running","tags":["present","participle"]}]
        rows=[{"lang_code":"en","word":w,"pos":"verb","senses":[{"glosses":[w]}],"forms":forms} for w in ("run","ran","running")]
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/"test.sqlite"
            build(io.StringIO("\n".join(map(json.dumps,rows))),p,"en","fixture","1","fixture","en")
            with closing(sqlite3.connect(p)) as db:
                self.assertEqual(db.execute("SELECT e.word FROM form f JOIN entry e ON f.entry_id=e.id WHERE f.normalized='running'").fetchall(),[("run",)])
    def test_unicode_and_atomic_failure(self):
        self.assertEqual(normalize(" E\u0301TÉ "), "été")
        with tempfile.TemporaryDirectory() as d:
            p=Path(d)/"bad.sqlite"
            with self.assertRaises(ValueError):build(io.StringIO("{bad"),p,"en","fixture","1","fixture","en")
            self.assertFalse(p.exists())
            self.assertFalse(p.with_name("bad.sqlite.partial").exists())
if __name__=="__main__":unittest.main()

