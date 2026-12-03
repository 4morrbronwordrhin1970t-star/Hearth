# Hearth Android two-page product contract

## Main navigation
Exactly two top-level destinations: Translation and Settings. No separate main
navigation destinations for conversation, camera, captions, files, history or models.
The Translation workspace is two natural source/result panels, not a row of mutually exclusive modes. Text entry, microphone, camera and attachment are composable input operations. A rotation icon on the upper panel changes its orientation in place; both language directions can be used while facing each other. Image recognition and file input return to the same translation flow. Screen reading is a separate overlay/real-time operation, live captions a separate capture operation. Retain the full conversation history workspace as a contextual action.
History is a contextual action. Android permission activities and overlays are
platform surfaces, not extra main navigation destinations. Existing deep links
map to the corresponding mode or nested resource view. Preserve the Hearth theme,
app identity, saved state and resource IDs.

## Translation workspace
Top: source/result panel language selection and direction swap.
Middle: original and result with compact icon actions for microphone, camera, attachments, playback, copy and flip. Microphone and OCR input feed the same translation task. Screen reading and live captions open as contextual running operations, not peer navigation tabs.
Bottom: Translation / Settings. Preserve drafts when switching modes.
No permanent model-family controls, setup wizard, or generic explanation cards
in the normal workspace. Source selection for OCR/ASR uses declared capabilities
and is not restricted to installed models; language detection is offered only
when the selected pipeline really supports it.

## Contextual language and capability picker
The picker owns selection of source/target language, compatible models, preparation
and switching. Search all catalog-supported languages, including not downloaded.
Each compact row: language, readiness, actual additional download size if known,
selection or download affordance. Show selected, ready, downloading, verification,
installation, paused, failed, incompatible and unsupported as distinct states.
Expand a row to compare compatible engines/models, direct vs pivot route,
additional bytes, installed and selected status. Offer automatic recommended
choice and explicit manual choice in the same view. No model-library detour.
A selected language can remain selected while resources are prepared.
Show exact missing capabilities and dependencies (translation, OCR, speech
recognition, voice), separately label optional TTS. Queue downloads inline;
show progress and retry there, enable the task only when mandatory resources
are actually installed and ready. Never silently change another workspace's
engine preference or language. Returning preserves input and selection.

## Settings root: exactly three sections
1. Models and language resources: compact installed/available summary and storage
   use, immediate resource management entry.
2. Downloads: active/queued/failed counts, real progress and immediate queue entry.
3. App settings: language and appearance shortcuts, other settings in secondary views.
No independent feature-setting directory, separate onboarding gateway, or repeated
model editor. Nested pages are not additional top-level navigation.

### Resource management
Default language-oriented view plus model-oriented view for technical management.
Filter by capability (translation / speech recognition / OCR / speech synthesis),
language, installed / not installed / incomplete. Search. Compact rows with name,
coverage, current state, additional bytes and one relevant primary action.
Expand details for family, format, provider, revision, dependencies, compatibility,
hash, license and technical tuning. Import and removal available here.
Selection mode supports select all eligible visible items, invert visible selection,
clear, and individual toggles. Selections outside the current filter remain visible
in the total selection count. Download action previews deduplicated physical
artifacts and dependencies, actual missing bytes, unknown size if applicable,
available storage, skipped installed/incompatible items. Never downloads merely
because a checkbox was toggled. Choose languages using the same capability planner
as the contextual picker. Multiple languages may share a single model; download
each artifact once. Uninstall is explicit and warns which language/function
coverage will be lost, especially shared resources.

### Downloads
First view: active/attention/completed filters, compact package rows, stage,
progress, transferred/total bytes and speed/ETA only when supported by telemetry.
Active row pause; paused row resume; failed row retry with actual error; installed
row reports readiness and optionally opens resource detail, never auto-activates.
Multipart dependencies grouped by package, file details collapsed.
Bulk select / select all eligible visible / invert / clear; bulk pause/resume/retry/
cancel and clear history where eligible. Distinguish deleting downloaded archives,
deleting queue records and uninstalling models. Destructive actions confirm
scope. Global pause/resume remain available without selection. Settings for
concurrency, backend, per-file connections, bandwidth, retry and destination
belong in a nested download-settings view; advanced diagnostics and transfer
results are not large permanent cards.

### App settings
First screen: interface language, theme and appearance (compact value rows).
Secondary: functional defaults, shortcuts, storage/data/history, advanced tools
and diagnostics. The feature workspace owns session-specific controls; global
defaults refer to the same settings contract. Engine tuning and compatibility
belong in model details or advanced settings. Extension administration is
advanced; file tasks remain in Translation.

## Layout and feedback
Use original Hearth typography, colors and touch targets. Compact 48–64 dp rows
where content fits; permit accessible wrapping and minimum touch areas. No
half-screen settings cards, repeated headings, empty decorative panels, or vague
descriptive paragraphs. A row shows what it is, current state/value, and available
action. Complex information expands only when requested. All controls have visible
state/result; disabled controls show why, failures show reason and recovery.
Use search, grouping and meaningful empty states. Preserve dynamic font sizing,
screen-reader semantics, and existing system permissions.

## Implementation ownership
Single capability/catalog/registry/download contract consumed by both contextual
pickers and resource management. Shared batch planning and queue state. Avoid
duplicating model-specific configuration inside translation, OCR, conversation or
caption UI. Selection is separate from preparation, installation and activation.
Existing native engines and model IDs retained; map legacy routes to nested
destinations, migrate preferences without deleting data.

## Acceptance
Two top-level destinations in normal phone UI; all existing modes reachable.
Select an uninstalled language, compare models, queue dependencies, monitor and
retry in place, return to same input, execute after readiness. Repeat for OCR,
ASR and TTS. Batch all/invert respects filter and eligibility, deduplicates shared
dependencies, previews actual missing transfer. Test pause/resume/retry, cancellation,
installation failures, shared-model removal, offline behavior, rotation/process
restore, accessibility, permissions, legacy routes and real Android execution.
This document is the revised target design, not evidence of implementation or
device acceptance.
