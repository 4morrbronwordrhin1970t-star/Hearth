# Source-derived architecture

The diagram is an output of the code, not a separate source of truth.

```sh
./gradlew -I scripts/architecture/report.gradle architectureReport
./gradlew -I scripts/architecture/report.gradle architectureCheck
```

The report task compiles the chosen Android variant and reads JVM class-file
references. It generates `build/architecture/index.html`, `architecture.json`,
`actual-packages.mmd`, and `report.md`. Select a package or a source file to
inspect its actual outgoing dependencies, then expand recursively. For the
Play source set, add `-PhearthArchitectureVariant=play`.

For a source-only inventory (including inactive source sets and native source
fragments), use:

```sh
python3 scripts/architecture/inspect.py --out build/architecture-source
```

Import candidates are distinguished from compiled references. Native include
relationships are not a native runtime call graph. Source-only and compiler-
generated classes are reported explicitly. The complete canonical upstream
and native sources must be available before full-product certification.

The strict check rejects unresolved package boundaries, lower-layer UI
dependencies, direct UI engine-adapter dependencies, missing compiled
relationships, unresolved class ownership, and parser errors. It does not
contain a per-file violation waiver list. Android manifest components retain
their public platform identities; their references remain part of the graph.

The target hierarchy is core (language, registry, resources, routing, tasks,
workspace), engine adapters, platform inputs/outputs/storage, feature
coordinators, and composed UI. Old mixed packages are reported as unresolved
architecture work rather than given a new cosmetic label.

## Compiled evidence browser

The HTML report supports responsibility layer, package and file views. Expand
an edge's evidence to inspect compiled member names and JVM descriptors.
`actual-layers.mmd` is generated in addition to the package graph. The December
5 Android FOSS QA checkpoint is documented in `docs/refactor/ARCHITECTURE-CHECKPOINT.md`.

For memory-constrained hosts the `compile-inputs.gradle` initialization script
can export the actual FOSS QA compiler dependencies after preparing libraries,
resources and Java build outputs. `compile-direct.sh` accepts a fresh output
folder and invokes the same Kotlin and Compose compiler versions. This does not
replace the full Gradle acceptance suite or the Play variant compilation.
