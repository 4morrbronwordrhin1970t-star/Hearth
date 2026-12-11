# Architecture design — draft based on initial audit

This design establishes proposed responsibility boundaries for the whole refactor.
It is not implemented or a final reviewed architecture. Use original Hearth
source as visual and original feature baseline, not V16. No new Gradle modules
are required simply to create boundaries.

## Dependency direction

```mermaid
flowchart TD
  UI[Original theme and composed workspace / settings] --> W[Workspace state and actions]
  UI --> Q[Resource management view state]
  W --> I[Input adapters: typed, ASR, camera, image, file]
  W --> S[Translation task service]
  W --> T[Read aloud service]
  Modes[Continuous captions / screen mode] --> I
  Modes --> S
  Modes --> T
  I --> Lease[Task and inference lease ownership]
  T --> Lease
  S --> Lease
  S --> Plan[Capability registry and route planner]
  Q --> Plan
  Q --> Store[Asset transfer, integrity and inventory]
  Plan --> Store
  S --> Engine[Existing CT2 / GGUF / Marian adapters]
  Engine --> Lease
  Engine --> Store
  Store --> Data[Existing app storage / persistence]
  Plan --> Meta[Declarative language and model descriptors]
```

Responsibilities:
- Registry: stable language identity, localized labels via original catalog,
  exact directed capabilities, adapters, resource IDs, download availability.
  No installation I/O or UI.
- Inventory: verified asset lifecycle and observable installed snapshot;
  durable transfer, verification, staging, commit, cleanup and removal.
  Reuse LocalModuleArchive, ModelIntegrity, FileDownloads, Ct2Package and
  corresponding existing adapters. Distinguish absent, queued, transferring,
  paused, failed, verified, installed, incompatible.
- Planner: resolve ready routes and joint two-direction preparation from one
  immutable registry/inventory snapshot. Route cost counts unique assets;
  maintain an explicit quality/compatibility policy and bound graph search.
  No implicit cloud fallback and no engine load from picker.
- Task service: accepted content plus source/target -> immutable route ->
  acquired lease -> load correct model -> chunked translation -> result/failure
  -> release. Cancellation and stale revisions must not publish results;
  release after native cleanup. Continuous modes reuse service with their own
  queue/overlay policies.
- Input adapters: produce typed content with language, origin, revision and
  optional media reference. OCR and ASR are not translation engines.
- Voice: existing VoicePlayer and backend adapters, output not input mode.
- Workspace: physical language pair, two panel contents, last edited side,
  revisioned pending task and results. Flipping presentation never changes
  logical side or model selection. Keep selection, capture, import and
  translation errors distinct.
- Settings: existing app preferences, advanced engine configuration and resource
  management. No model-install internals in settings or workspace UI.
- Diagnostics: stable task/model/route/asset identity, stage and original cause.
  No credentials or raw private translated text in diagnostic records.

## Extension contract

A new supported downloadable model adds one declarative descriptor (stable ID,
adapter version, exact directions, source origin, asset URL/bytes/hash, file
manifest requirements, compatibility and optional quality metadata).
An imported model derives the same descriptor from validated local manifest.
Languages are selectable from known compatible descriptors even without
installed assets; local-only unknown future imports are discovered upon import.
One existing adapter handles compatible models. A truly new runtime needs an
adapter and validation tests, not edits in each UI. Preserve all old
ct2-local-* IDs and adapter names; model package compatibility matters.
Separate starter resource recommendation from actual catalogue authority.

## Product / visual composition

Keep translation and settings as the only primary destinations. In each
translation panel use original light input treatment (transparent text field,
glassPanel, original type and token spacing); use original language picker,
feature sheet and compact icon controls. Show one mic, one import action
(camera/image/file choices), one read-aloud action and contextual copy/clear.
No duplicated camera controls, repeated direction labels, or generic raised
card around every control. Place panel-flip affordance where it affects
presentation. Resource preparation is contextual to selected pair; show a
single action for necessary assets and current progress/failure, with
advanced engine choices behind existing feature sheet. Persistent captions and
screen overlay are work modes, not parallel home cards. Keep original settings
hierarchy/list/controls; include resource library/downloads and relevant batch
operations while preserving external routes and storage keys.

Reuse AppDesign, FeatureBackdrop, glassPanel, Type, MinimalPalette,
HearthComponents, FeatureControls, original settings controls, language picker
and download UI. Review call sites before changing a primitive. Add a
translation-specific composing component rather than modifying global HearthCard
to compensate for a wrong choice in the workspace. Design previews remain
unaccepted until actual running captures in light/dark and original comparison.

## Implementation and verification gates

1. Recover and compare complete original/canonical V16 tree; map native and
   desktop callers and all historical changes. Record root causes, not lexical
   matches. Complete stage A.
2. Finalize registry/inventory/task contracts and visual composition against
   original sources. Verify UI flows and versioned persistence.
3. Implement registry and planner, then task lifetime, input/output adapter
   integration and workspace/navigation/visual composition. Regression test
   each stage. Preserve package ID, signer, model IDs, preferences and database.
4. Test static/JVM/integration/real model/Android runtime independently. Use
   actual ARM64 Android runtime; fresh and upgrade installs, model download
   failures and recovery, rapid edits/capture transitions, all listed pages and
   light/dark captures. Quality test actual outputs, not merely nonempty strings.
5. Full build/lint, verify APK signature and SHA, then publish final GitHub asset
   and independently confirm public download. No version promotion from draft.
