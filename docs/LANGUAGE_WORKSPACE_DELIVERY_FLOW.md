# Hearth language workspace delivery flow

## Single objective

Turn Hearth into one content-centered language workspace, preserving its
existing translation, conversation, capture, OCR, live captions, voice and
offline resource behavior. No separate product mode per input shape or model.
The architecture contract is LANGUAGE_WORKSPACE_ARCHITECTURE.md.

## Ordered gates

| Gate | Work | Exit evidence |
|---|---|---|
| 1 Product contract | One workspace, word/phrase/sentence/document presentation, optional enrichment, existing inputs/outputs retained | Approved product scope |
| 2 Architecture | Existing content, common task state, one execution boundary, capability routing, verified inventory and platform adapters | No parallel business task systems; identity, status and resource-admission contracts compiled on both targets |
| 3 Business flow | Test the whole path with replaceable ports: input, intent, readiness, preparation, execution, independent output, cancellation, retry and revision changes | Repeatable common and platform-controller scenarios; failures and missing resources never masquerade as success |
| 4 Actual capabilities | Connect the verified translation, lexical, morphology, syntax, understanding and original capture/voice implementations via their existing adapters | Real data/model inference through the common path; no new business-layer task orchestration |
| 5 Resource lifecycle | Unified discovery, compatibility, pinned installation, import, update, removal, retry, provenance and integrity | Actual resource operations and invalid-resource tests on both platforms; weights remain external |
| 6 Product integration | Same logical workflow on Android and desktop; platform-native layout; preserve existing product behaviors | Real user journeys, accessibility, lifecycle, and regression acceptance |
| 7 Delivery | Build fresh native runtimes, test signed APKs and desktop installers, verify manifests and release | Reproducible, verified artifacts and GitHub publication |

A gate is passed by its exit evidence, not by a count of new files or by a
native component working in isolation. Keep already-developed capabilities;
integrate them in dependency order without rebuilding verified data.
A failed gate returns to the specific contract or adapter responsible.
Do not invent alternative business controllers, resource catalogues, or model
pipelines to make an individual feature easier to implement.

## Business-flow acceptance

- Typed, microphone, image/OCR and file input converge on LanguageContent.
- Content changes invalidate every obsolete result and pending intent.
- Content classification suggests actions; it never mandates AI or syntax.
- Translation executes independently of optional analyses.
- The same task state distinguishes running, needs resources, unavailable,
  complete, failed and cancelled. A verified resource installation resumes only
  an outstanding intent, never a cancelled or outdated request.
- Explicit model choices do not silently fall back; same-language requests need
  no translation model. Actual adapters own native resources and cancellation.
- Lookup/analysis/understanding have independent results, reuse available
  evidence, and do not erase translation.
- Documents preserve boundaries and use the existing contextual translation
  policy; token limits are enforced by the actual native runtime.
- Android and desktop use the common contracts; platform-specific acquisition,
  display and model I/O are adapter responsibilities.

## Engineering decisions

Reuse approved product choices and existing architecture. A product interaction,
policy, or substantial alternative requiring owner preference is a decision
point; technical implementation, testing and recovery proceed within these
established constraints. Do not distribute unverified packages or change unrelated
services, projects, or agent instruction files.
