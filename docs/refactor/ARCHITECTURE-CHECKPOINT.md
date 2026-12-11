# Compiled architecture checkpoint — 2026-12-05

Base: V16 `615a603f67bbc3ab1d11fc3690427fecec7400b6`. This is the prepared Android source tree, not a release.

342 production files were relocated by ownership. Feature coordination, platform resources/storage/registry/tasks, engine adapters, inputs/outputs and visual composition are separated. Model registration and engine session creation are distinct; cloud configuration discovery and voice previews use task services. Existing Android manifest component identities remain stable and their references are visible in the graph. No file-level violation waivers were added.

## Verified evidence

- Kotlin 2.2.0 + Compose compiler, actual Gradle-resolved FOSS QA classpath: complete application source compilation exit 0 (`cli-compile-3.log`, `cli-compile-3.exit`). This is direct compiler validation, not a full Gradle packaging build.
- `compiled-graph-final/architecture.json`: 525 source files, 522 compiled source owners, 2,853 mapped classes plus 4 generated resource classes, 2,798 unique cross-file class dependencies, 10,973 unique cross-file member references. Three source-only files are the inactive Play variant.
- Strict checker exit 0, no parser errors, unresolved mapped ownership or violations. Previous compiled graph had 47 boundary violations. The checker also covers direct UI native engine calls and registered factory access; these are explicit rules, not proof of all semantic invariants.
- Host policy tests: 52 passed (`host-after/junit.log`). The inventory audit passed shared asset, installation identity and transfer state assertions.

## Browsing actual implementation

Open `../refactor-audit/architecture/compiled-graph-final/index.html`. Select responsibility layer, package, or source file, search by feature and expand direct or transitive dependencies. Each relation links to file paths and compiled member references. `actual-layers.mmd` and `actual-packages.mmd` are generated from the same data. The JSON includes source hashes, inactive sources and generated classes. Arrows represent static references, not runtime call order.

## Remaining acceptance

Complete canonical source recovery (including desktop/native source), Play compilation and full Gradle checks, task/input lifecycle and resource-operation ownership audit, and final release acceptance remain open. No APK was rebuilt or published; application ID, native binding identity, signing identity and model/preference identifiers were retained. Original UI visual primitives were not redesigned in this checkpoint.
