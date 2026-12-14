#!/usr/bin/env python3
"""Append local, unpublished resource declarations to a validation-only catalog copy.
Never pass a production source path as the output; this catalog must not ship."""
import argparse,json,pathlib
def main():
    p=argparse.ArgumentParser(description=__doc__)
    for n in ("catalog","manifest","output"):p.add_argument(n,type=pathlib.Path)
    a=p.parse_args()
    if a.output.exists() or a.output.resolve()==a.catalog.resolve():raise FileExistsError(a.output)
    rows=json.loads(a.manifest.read_text())["resources"]
    q=lambda s:json.dumps(s,ensure_ascii=False)
    items=[]
    for r in rows:
        fields=[q(r[k]) for k in ("id","file","language","format","gloss_language","source","revision","license")]+[str(r["entries"]),str(r["bytes"])+"L",q(r["sha256"]),str(r["installed_bytes"])+"L",q(r["installed_sha256"])]
        items.append("        Pack("+",".join(fields)+',baseUrl="https://example.invalid/validation-only"'+(",hasSpellingIndex=true" if r.get("spelling_index") else "")+")")
    before,after=a.catalog.read_text().split("    val packs=listOf(",1)
    body,tail=after.split("\n    )",1)
    a.output.write_text(before+"    val packs=listOf("+body.rstrip().rstrip(",")+",\n"+",\n".join(items)+"\n    )"+tail)
if __name__=="__main__":main()
