# Local module extension (work in progress)

This branch introduces a data-only offline package interface shared by Android and desktop. It keeps the existing native runtimes and built-in catalog. The implemented adapters are **CT2 Marian mode 0** (fixed target; compatible SentencePiece models) and the existing **GGUF translation runtime profiles** (HY-MT 1.5/2, TranslateGemma, EuroLLM, Riva). The module declares source languages, target language, attribution and pinned components. Existing v1 packages remain unchanged. The SHA-256 values bind the user-imported bytes, not publisher identity.

Import the ZIP from Android Models → Translation ("Import local translation module" for CT2, "Import local GGUF module" for GGUF) or the desktop Models page ("Import local module"). Import verifies all files, installs locally, registers the model and keeps activation separate. A model identity cannot overwrite an existing identity. Use a new ID for a changed model revision. No executable or network-fetched dependency is loaded by the manifest.

## Creating a package
```
python3 scripts/pack-local-module.py create ./converted-model ./latin-to-english.zip \
  --id ct2-local-opus-itc-en \
  --label "OPUS-MT Latin to English" --source la --target en \
  --license Apache-2.0 \
  --origin https://huggingface.co/Helsinki-NLP/opus-mt-itc-en
python3 scripts/pack-local-module.py verify ./latin-to-english.zip
```
The directory must contain actual compatible CTranslate2 weights, config, vocabulary and source/target SentencePiece tokenizers. The packer accepts original names source.spm / target.spm and maps them to the filenames Hearth's native mode 0 opens. No weights are included with this branch. The packer does not convert arbitrary model formats or prove translation quality.

A candidate for the Latin → English pack is the Apache-2.0 source model Helsinki-NLP/opus-mt-itc-en (publisher lists lat_Latn); a third-party INT8 CT2 conversion is manancode/opus-mt-itc-en-ctranslate2-android. Its actual compatibility and output must be tested before release.

## Adapter boundaries
The manifest protocol distinguishes kind and adapter. Supported GGUF profiles are selected using `--adapter gguf-hy-mt-v1`, `gguf-hy-mt2-v1`, `gguf-translategemma-v1`, `gguf-eurollm-v1`, or `gguf-riva-v1`. The corresponding existing runtime must support the actual GGUF architecture and chat format. Pass the actual GGUF weight file as the first packer argument. For example:

```sh
python3 scripts/pack-local-module.py create ./model.gguf ./custom-model.zip --id gguf-local-custom-v1 --label "Custom TranslateGemma" --adapter gguf-translategemma-v1 --source la zh fr ko --target la zh fr ko en --license "Model publisher license" --origin local
```

Language declarations are user-provided capability metadata, not an assertion that weights actually know those languages. Other model architectures, TTS, speech recognition, and OCR still require adapters and runtime/UI integration. Unknown adapters fail. New local packages permit up to 8 GiB per file, 16 GiB expanded total, with a 64 MiB free-disk reserve; the existing v1 CT2 500 MB bound remains. The 16-entry inventory bound applies to these translation adapters. No model weight is bundled.

## Test
```
python3 scripts/test-local-module-pack.py
```
The Python tests exercise package generation and invalid-package rejection using explicit test-only bytes. The JVM smoke exercises the actual shared Kotlin parser and installer, not model inference. Real Android/Windows builds and a native model translation test are required for release.

## Verified host acceptance

The VPS host tests compile the actual shared importer, Android CT2 catalog/archive and GGUF model store, and desktop model library. A real 61.2 MiB Latin-to-English CT2 package was imported and restored, and the CT2 model ran with networking isolated using the Python CTranslate2 4.6.2 runtime. GGUF tests use deliberately synthetic fixture bytes and prove only manifest, selection, persistence and integrity behavior. Full Android/Windows installation packages and native GGUF inference are not yet validated.


### English to Latin

Use `ct2-marian-latin-v1` for the OPUS-MT en-itc model targeting Latin. Native mode 6 supplies the trained `>>lat_Latn<<` token. The app routes among installed CT2 models automatically when a CT2 translator is selected; typed translation picks a direct path before a multi-hop path. Install the Latin-to-English, English-to-Latin and SMaLL-100 models for two-way Latin translation with all languages covered by SMaLL-100.
