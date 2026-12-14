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

## 同步交互和代码架构

在 product-features.json 的同一条记录中维护稳定编号、操作结果、双端源码入口和关键函数。保留既有的 action、android、desktop 字段，bindings 按源码文件列出需要保留的关键函数声明。改动时检查操作语义、来源和实际调用，再同步两份规范。

    python3 scripts/architecture/sync-workspace.py --write
    python3 scripts/architecture/sync-workspace.py
    python3 -m unittest discover -s scripts/architecture -p test_workspace_sync.py

第一条命令同时刷新两份文档的标记区。第二条命令检查编号、源码归属、函数声明、两端 UI 和活动入口的源码指纹及两份文档。附加 --inventory 路径可输出界面检查清单。Gradle 初始化脚本提供 syncWorkspaceMap 和 checkWorkspaceMap。架构报告及检查使用同一检查，入口变化时需先同步。实际调用关系仍由编译图和 verify-product.py 核对。人工验收记录保存在阶段检查点。
