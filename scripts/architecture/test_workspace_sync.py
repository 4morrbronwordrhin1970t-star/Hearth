"""Exercise both generated contracts using a disposable miniature source tree."""
from pathlib import Path
import json, shutil, subprocess, sys, tempfile, unittest

class WorkspaceSyncTest(unittest.TestCase):
    def setUp(self):
        env = tempfile.TemporaryDirectory()
        self.addCleanup(env.cleanup)
        root = Path(env.name)
        self.script = root/'scripts/architecture/sync-workspace.py'
        self.script.parent.mkdir(parents=True)
        shutil.copyfile(Path(__file__).with_name(self.script.name),self.script)
        self.catalog = self.script.with_name('product-features.json')
        self.flow = dict(id='test',title='Translation',action='Translate a selection',
            android=['Entry.kt'], desktop=[],bindings={'Entry.kt':['submit']})
        self.save()
        self.ui = root/'app/src/main/java/com/sal7one/transiber/ui/Entry.kt'
        self.ui.parent.mkdir(parents=True)
        self.ui.write_text('fun submit() {}')
        self.docs = [root/'docs'/n for n in ('ANDROID_TWO_PAGE_PRODUCT_CONTRACT.md','LANGUAGE_WORKSPACE_ARCHITECTURE.md')]
        self.docs[0].parent.mkdir()
        for p in self.docs:p.write_text('# Original\n')
        self.run_sync('--write')
    def save(self):
        self.catalog.write_text(json.dumps([self.flow]))
    def run_sync(self,*args,ok=True):
        out=subprocess.run([sys.executable,str(self.script),*args],capture_output=True,text=True)
        self.assertEqual(out.returncode==0,ok,out.stderr)
    def test_one_change_updates_both(self):
        self.flow['action']='Translate a word'
        self.save()
        self.run_sync(ok=False)
        self.run_sync('--write')
        for p in self.docs:
            self.assertTrue(p.read_text().startswith('# Original\n'))
            self.assertIn('Translate a word',p.read_text())
        self.run_sync()
    def test_code_drift_and_repeat_write(self):
        self.ui.write_text('fun submit() { println(1) }')
        self.run_sync(ok=False)
        self.run_sync('--write')
        both=[p.read_bytes() for p in self.docs]
        self.run_sync('--write')
        self.assertEqual(both,[p.read_bytes() for p in self.docs])
    def test_missing_symbol_rejected_even_on_write(self):
        self.ui.write_text('fun submitLater() {}')
        self.run_sync('--write',ok=False)
    def test_missing_or_duplicate_owner(self):
        duplicate=self.ui.parent/'other'/self.ui.name
        duplicate.parent.mkdir()
        shutil.copyfile(self.ui,duplicate)
        self.run_sync('--write',ok=False)
        duplicate.unlink()
        self.ui.unlink()
        self.run_sync('--write',ok=False)
    def test_single_edited_doc(self):
        self.docs[1].write_text(self.docs[1].read_text().replace('Entry.submit()','Entry.old()'))
        self.run_sync(ok=False)
    def test_platform_entry_outside_ui(self):
        (self.ui.parent.parent/'Main.kt').write_text('class Main : ComponentActivity()')
        self.run_sync(ok=False)
if __name__=='__main__':unittest.main()
