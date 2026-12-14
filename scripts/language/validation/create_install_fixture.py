"""Build two real, tiny SQLite test resources and a test-only catalog. No production mutation."""
import sys, pathlib, json, hashlib
sys.path.insert(0,str(pathlib.Path(__file__).resolve().parents[1]))
from build_lexicon import build
from package_resources import package,kotlin
root=pathlib.Path(sys.argv[1]);root.mkdir(parents=True,exist_ok=True)
data=root/"data";data.mkdir()
previous=None
for version,definition in [("fixture-v1","first definition"),("fixture-v2","second definition")]:
    db=data/(version+".sqlite")
    entry={"word":"saluton","lang_code":"eo","pos":"intj","senses":[{"glosses":[definition],"translations":[{"lang_code":"zh","word":"你好"}]}]}
    build([json.dumps(entry,ensure_ascii=False)],db,"eo","https://example.invalid/hearth-test-fixture",version,"test-only","zh")
    digest=hashlib.sha256(db.read_bytes()).hexdigest()
    db.with_suffix(".manifest.json").write_text(json.dumps({"sha256":digest,"replaces":[previous] if previous else []}))
    previous="lexicon-"+digest
rows=package(data,root/"archives")
kotlin(rows,"https://example.invalid/hearth-fixtures",root/"LanguageResourceCatalog.kt")
assert len(rows)==2
print("fixture declarations:",[(row["revision"],row["id"]) for row in rows])
