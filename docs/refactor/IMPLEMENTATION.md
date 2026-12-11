# Source implementation checkpoint — 2026-12-05

Canonical base: V16, 615a603f67bbc3ab1d11fc3690427fecec7400b6.
Modified prepared project: /opt/hearth-dev/android-v8-build/build-v8.
This is a source checkpoint, not a public release or device-accepted build.

Implemented:
- Registry composition root for CT2, GGUF, Marian and announced downloadable archive
  routes. TranslationLanguageSetup and InstalledTranslationModels use it.
- Starter descriptors provide exact pre-install directional capabilities; generic
  library rows and pinned installation identity checks reuse those descriptors.
- Joint two-direction preparation, shared model cost, bounded graph planning,
  background planning and queue reuse. Bounded search returns a valid fallback
  rather than an incomplete route.
- Shared serialized TranslationTaskSession for ordinary text workflows. Existing
  caller-specific leases and continuous caption queues remain intact.
- Auto-routed offline file provider, ordinary caption graph selection without a
  forced explicit model, and shared snapshot routing for camera/reading.
- Shared editable panel composition with the original glassPanel, spacing,
  palette, font, language picker, feature options and original settings hierarchy.
  Speech controls track the originating panel. No global theme primitive changed.
- WORKSPACE-PREVIEW.html: static source-derived composition with original artwork,
  not device screenshots.

Evidence under ../refactor-audit:
- implementation/compile-android{,-2,-3}.log and matching exit files: all zero.
  Latest compile: 64 tasks, BUILD SUCCESSFUL.
- implementation-host-2/junit.log: 52 tests.
- implementation-runtime/ct2-junit.log: 14 tests (9 CT2 fixture + 5 task session).
- implementation/registry-junit.log: 7 tests against compiled production app
  and library classes (including 4 existing language plan tests).
- implementation-runtime/pair-plan-reproduction.log: joint plan regression PASS.
- implementation-runtime/archive-runtime.log: actual archives stage/verify/publish/
  register/restore and both exact routes PASS.
- implementation-runtime/installed-latin-inference.json: actual CPU inference,
  12 cases, nonempty outputs but known weak translations. Not Android JNI.

Open work: full canonical/original source recovery, inventory event ownership,
complete task/input state extraction and legacy caption/desktop paths; device
UI/runtime, upgrade and final release acceptance. The local English-to-Latin
outer archive digest still differs from the publisher pin; pin unchanged.
No version, signing identity, app ID or remote release changed.
