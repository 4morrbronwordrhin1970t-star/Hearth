# Shared registry integration

The language inventory is independent of downloaded model state. Android and desktop project their existing model catalogues into the core CapabilityRegistry and LanguageRegistry, and use CapabilityRouter for compatible installed candidates. The core ResourcePin records source, digest, byte count, revision and optional ranged transfer metadata; ResourceInventory separates installation from transport state. ResourceBatch includes unfinished active reservations while deduplicating queued assets.

The translation workspace owns input revision, active side and direction. The desktop root exposes translation and settings as its primary destinations. Contextual model resources, dialogue history, face-to-face rotation, file/image import and language-based batch management are composed from the existing desktop theme and components. Android retains its existing caption and camera flows and connects them to the shared language/translation infrastructure.

Architecture evidence is generated from compiled JVM invocation sites, member references and source ownership. The feature index links to these relationships. Native include relationships are not a native runtime call graph.

## Verification
- Android FOSS QA and desktop Kotlin compilation completed; the unchanged bridge/runtime dependencies are reused.
- Host tests: 21 passed, including actual desktop catalogue construction (46 platform-visible cards, 72 pinned resource definitions), unavailable-runtime discovery, direction and revision behavior, import bounds, route costs and active download reservations.
- Android: fresh D8, aligned and verified debug signature; package identity com.sal7one.transiber.qa and original ARM64 native/assets retained byte-for-byte.
- Windows: seven packaged application module class inventories compared with their compiler artifacts; installer built using the previously verified launcher/runtime distribution.
- Architecture strict checks: Android 2908/2908 class ownership, desktop 1230/1230; zero detected package-boundary violations.
- These are not full release certification: Play Gradle acceptance, actual platform runtime exercises, desktop physical-camera capture, complete native execution graphs, and convergence of remaining platform-specific live coordinators are outstanding.
