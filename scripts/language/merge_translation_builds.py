#!/usr/bin/env python3
"""Merge only the six freshly rebuilt, independently verified translation artifacts."""
import hashlib, json, pathlib, shutil, sys
root = pathlib.Path(__file__).resolve().parents[2]
sys.path.insert(0, str(root / 'scripts'))
from native_abis import ABIS, source_set_digest, update_checksums, verify_elf
source = pathlib.Path(sys.argv[1])
libroot = root / 'common-jni/src/main/jniLibs'
record_path = root / 'common-jni/src/main/assets/licenses/translation/runtime-build.json'
def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()
specs = [(abi, 'cpu') for abi in ABIS] + [('arm64-v8a', backend) for backend in ('vulkan','opencl')]
combined = None
for abi, backend in specs:
    folder = source / f'translation-{abi}-{backend}'
    record = json.loads((folder / 'runtime-build.json').read_text())
    assert record['llama_revision'] == '64e9bceb2c3a856efed96feda784a50947049feb'
    assert record['ndk'] == '27.0.12077973'
    assert all(digest(root / name) == sha for name,sha in record['sources'].items())
    if combined is None:
        combined = {k:v for k,v in record.items() if k not in ('binaries','vulkan','opencl','architectures')}
        combined.update(binaries={}, architectures=sorted(ABIS))
    assert record['sources'] == combined['sources']
    if backend == 'cpu':
        binary = record['binaries'][abi]
        combined['binaries'][abi] = binary
        assert binary['name'] == 'libtransiber_translation.so'
    else:
        metadata = record[backend]
        assert metadata['abi'] == abi
        binary = metadata['binary']
        combined[backend] = metadata
        assert binary['name'] == f'libtransiber_translation_{backend}.so'
    assert binary['sourceSetSha256'] == source_set_digest(record['sources'])
    path = folder / binary['name']
    assert path.stat().st_size == binary['bytes'] and digest(path) == binary['sha256']
    verify_elf(abi, path.read_bytes())
    shutil.copy2(path, libroot / abi / path.name)
    print('Verified native rebuild', abi, backend, binary['sha256'])
assert set(combined['binaries']) == set(ABIS)
record_path.write_text(json.dumps(combined,indent=2)+'\n')
update_checksums(libroot)
