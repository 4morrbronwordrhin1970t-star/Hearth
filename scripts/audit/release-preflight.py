#!/usr/bin/env python3
"""Fail closed on incomplete audit/acceptance. This is not an APK verifier or publisher."""
import argparse,csv,json,pathlib,sys
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--inventory',required=True,type=pathlib.Path)
p.add_argument('--checks',required=True,type=pathlib.Path)
a=p.parse_args()
required={'source_tree','semantic_review','dependency_boundaries','navigation_host','route_cost_regression','full_gradle_tests','lint','native_inference','all_models','all_controls','clean_install','upgrade_install','failure_recovery','new_apk_identity','source_commit_binding'}
rows=list(csv.DictReader(a.inventory.open()))
checks=json.loads(a.checks.read_text())
errors=[]
if not rows:errors.append('Empty inventory')
unresolved=[r for r in rows if r['availability']!='exact']
if unresolved:errors.append(f'{len(unresolved)} canonical source blobs unresolved')
unreviewed=[r for r in rows if r['responsibility_review']!='reviewed' or r['dependency_review']!='reviewed' or r['disposition']=='pending']
if unreviewed:errors.append(f'{len(unreviewed)} source entries not semantically reviewed')
for k in sorted(required):
 c=checks.get(k,{})
 if c.get('status')!='passed':errors.append(f'{k}: {c.get("status","missing")}')
 elif not c.get('evidence'):errors.append(f'{k}: no evidence')
if errors:
 for e in errors:print('BLOCK:',e)
 sys.exit(1)
print('Audit/acceptance evidence preflight passed. Still run APK and publication verification.')
