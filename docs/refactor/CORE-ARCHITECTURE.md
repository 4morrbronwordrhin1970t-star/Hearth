# Hearth core architecture

Language and model identity, available resources, capability routing, task execution, and native engine ownership are separate responsibilities.

- `hearth-core/.../registry/LanguageRegistry.kt`: language discovery from declared capabilities; not installed weights.
- `hearth-core/.../registry/ModelRegistry.kt`: immutable identities and shared pins. `CapabilityRegistry` combines language/model indexes.
- `hearth-core/.../routing/CapabilityRouter.kt`: compatible/installed model selection. TranslationLanguagePlan and OfflineTranslationRoutes handle missing assets and direct/multi-hop direction.
- `hearth-core/.../resources/ResourceCoordinator.kt`: shared deduplication, storage budget and transfer admission. Android ResourceManager and DesktopLanguageResources/ModelController supply platform state and transport.
- `hearth-core/.../tasks/TaskService.kt`: shared LanguageContent, text processing, ordered translation routes, image validation, recognition finality, and speech execution. TaskQueue controls bounded serialized admission for pipeline and file-task sessions.
- `hearth-core/.../engines/EngineLifecycle.kt`: keyed engine ownership, reuse, replacement, cancel and release after accepted calls. Android translation/recognition/OCR/local speech and desktop translation/OCR/local speech owners use it.

Features own input capture, presentation, and provider-specific configuration; they do not own a second copy of these shared responsibilities. JNI and platform transport interfaces retain platform-specific implementations.

The compiled graphs, not this summary, establish current dependencies. Android FOSS QA and desktop JVM compiler inputs were checked; all 4,229 discovered classes map to source, with zero violations of the architecture check's implemented rules. This is not a native runtime trace or proof of feature completeness. Device/OS execution, Play flavor and full Gradle test suites were not validated in this round. Desktop physical-camera capture is not implemented. Streaming capture and platform API ownership remain platform-specific.
