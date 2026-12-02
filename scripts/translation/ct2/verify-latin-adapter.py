#!/usr/bin/env python3
"""Host regression against the published model; derived tokenizer must come from Kotlin."""
import argparse
import hashlib
import json
import random
from pathlib import Path
import sentencepiece as sp

parser = argparse.ArgumentParser()
parser.add_argument("original", type=Path)
parser.add_argument("derived", type=Path)
args = parser.parse_args()
original = sp.SentencePieceProcessor(model_file=str(args.original))
derived = sp.SentencePieceProcessor(model_file=str(args.derived))
prefix = ">>lat_Latn<<"
cases = ["Rome is in Italy.", "We read books.", " café — test ", "a\nb", "漢字", "123!", "  whitespace  "]
random.seed(42)
alphabet = "abcXYZ éüà漢字.,!123\n\t"
cases += ["".join(random.choices(alphabet, k=random.randint(1, 100))) for _ in range(1000)]
cases = [case for case in cases if case.strip()]
boundary_differences = 0
for case in cases:
    expected = [prefix] + original.encode(case, out_type=str)
    actual = derived.encode(prefix + " " + case, out_type=str)
    assert actual[:1] == [prefix], (case, actual)
    assert derived.decode(actual[1:]) == original.decode(expected[1:]), (case, expected, actual)
    boundary_differences += int(actual != expected)
print(json.dumps({"cases": len(cases), "prefix_or_decoded_content_mismatches": 0, "token_boundary_differences": boundary_differences, "sourceSha256": hashlib.sha256(args.original.read_bytes()).hexdigest()}))
