#!/usr/bin/env python3
"""Recover pinned Git blobs from existing local loose objects and non-delta pack entries."""
import argparse,csv,hashlib,pathlib,struct,zlib
p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--inventory',type=pathlib.Path,required=True)
p.add_argument('--objects',type=pathlib.Path,required=True)
p.add_argument('--output',type=pathlib.Path,required=True)
a=p.parse_args()
rows=[r for r in csv.DictReader(a.inventory.open()) if r['availability']!='exact']
needed={r['git_blob_sha1'] for r in rows}
locations={}
for idx in (a.objects/'pack').glob('*.idx'):
 b=idx.read_bytes()
 if b[:4]!=b'\xfftOc' or struct.unpack_from('>I',b,4)[0]!=2:continue
 n=struct.unpack_from('>I',b,1028)[0]
 for i in range(n):
  sha=b[1032+i*20:1052+i*20].hex()
  if sha not in needed:continue
  off=struct.unpack_from('>I',b,1032+24*n+4*i)[0]
  if off>>31:off=struct.unpack_from('>Q',b,1032+28*n+8*(off&0x7fffffff))[0]
  locations[sha]=(idx.with_suffix('.pack'),off)
def get(sha):
 loose=a.objects/sha[:2]/sha[2:]
 if loose.is_file():
  raw=zlib.decompress(loose.read_bytes())
  header,data=raw.split(b'\0',1)
  if header==b'blob '+str(len(data)).encode():return data
 if sha not in locations:return None
 path,off=locations[sha]
 with path.open('rb') as f:
  f.seek(off);h=f.read(1)[0];typ=(h>>4)&7;size=h&15;shift=4
  while h&128:
   h=f.read(1)[0];size|=(h&127)<<shift;shift+=7
  if typ!=3:return None
  dec=zlib.decompressobj();pieces=[]
  while not dec.eof:
   chunk=f.read(65536)
   if not chunk:raise ValueError('Truncated pack entry')
   pieces.append(dec.decompress(chunk))
  data=b''.join(pieces)
  if len(data)==size:return data
 return None
count=0
for r in rows:
 sha=r['git_blob_sha1']; data=get(sha)
 if data is None:continue
 assert hashlib.sha1(b'blob '+str(len(data)).encode()+b'\0'+data).hexdigest()==sha
 rel=pathlib.PurePosixPath(r['path'])
 assert not rel.is_absolute() and '..' not in rel.parts
 target=a.output/rel
 target.parent.mkdir(parents=True,exist_ok=True)
 if target.exists():assert target.read_bytes()==data
 else:target.write_bytes(data)
 count+=1;print('Recovered',r['path'])
print('Recovered paths:',count)
