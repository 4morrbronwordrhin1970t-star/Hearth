#!/usr/bin/env python3
"""Verify the first capability-module boundary against production source imports."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[2]
core = root / "hearth-core/src/commonMain/kotlin/com/sal7one/hearth/core"
modules = ["dictionary", "spelling", "morphology", "syntax", "translation", "understanding"]
prefix = "com.sal7one.hearth.core.tasks."
for module in modules:
    folder = core / "tasks" / module
    sources = list(folder.glob("*.kt"))
    assert sources, f"Missing module {module}"
    for path in sources:
        source = path.read_text()
        assert re.search(r"^package " + re.escape(prefix + module) + r"$", source, re.M), path
        for name in re.findall(r"^import ([\w.*]+)", source, re.M):
            assert not name.startswith(("android.", "androidx.", "com.sal7one.transiber.", "com.sal7one.common_jni.", "com.sal7one.hearth.desktop.")), (path, name)
            assert not any(name.startswith(prefix + other + ".") for other in modules if other != module), (path, name)
# Require real production callers, not just fixture-only modules.
callers = (core / "tasks/LanguageUnderstandingTask.kt").read_text() + (core / "workspace/LanguageWorkspace.kt").read_text()
for name in ("DictionaryTask.direct(", "SpellingTask.assess(", "MorphologyTask.execute(", "SyntaxTask.execute(", "TranslationTask.execute(", "UnderstandingTask.execute("):
    assert name in callers, f"Missing production call: {name}"
print("PASS: six capability module packages, import boundaries and production calls")
