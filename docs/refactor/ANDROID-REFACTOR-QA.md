# Android refactor QA checkpoint — 2026-12-05

Baseline: V16 commit 615a603f67bbc3ab1d11fc3690427fecec7400b6.
Base tree: b092fd78eaf445ccd0655b34e16a036c496c2a07.

## Product implementation

Language-scoped workspace input, shared editable panels, independent speech
recognizer and voice choices, shared resource inventory, asset-aware language
planning, and one translation task owner connect the Android features to the
existing model adapters. The original theme and Android component identities
are retained. Language resource selection does not change caption engine
preferences. Bulk translation preparation jointly selects the models needed
by the chosen languages and counts shared transfer identities once.

## Verification

- Standard Gradle Kotlin compilation and R8 minification completed.
- FOSS QA package task succeeded using the existing prepared ARM64 native
  inputs and explicitly excluding lintVitalFossQa. Full lint is blocked by
  unavailable cached lint/annotation-extraction dependencies.
- SHA-256: 4d99dab03fc073a5bfc68c8a3acf833d93d87d6017ab5b89e1094f042d7dbdb7.
- APK: 108634576 bytes, com.sal7one.transiber.qa, version 0.30.13 / 128,
  ARM64, unchanged SHA-256 signing certificate, zipalign and APK verification
  passed. All 34 bundled native libraries match the previous V16 APK exactly.
- Host tests: 59 core, 9 registry/workspace, 32 shared task/CT2/caption:
  100 passing tests total in these selected suites.
- Compiled architecture: 530 source files, 2897 mapped classes, 2824
  relationships, zero violations of the configured boundary rules.
- Official release metadata confirms the existing English-to-Latin archive
  digest. The full replacement archive download timed out; local mismatching
  archive is not treated as a publisher-verified package.

## Scope and release

The canonical source overlay preserves the original multi-platform Gradle
configuration and includes exact V16 base-tree identity. It does not include
VPS-specific native/build preparation settings, generated APKs, signing stores,
or model weights. 3445 of 3527 original blob paths were recovered and
hash-verified; the remaining 82 paths are listed in remaining-original-files.json.
The Play build still lacks the ML Kit dependency. The full desktop build,
complete source/semantic audit, Android device interactions and actual Android
JNI inference remain unverified. This QA artifact is private and not a release.
