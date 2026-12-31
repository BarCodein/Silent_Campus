"""Prepare isolated cache-failure fixtures and check cache-key separation.

Never modifies the source cache. Destinations must be new test copies under target-round14/D.
"""

from __future__ import annotations

import argparse
import json
import shutil
import sys
from pathlib import Path

sys.dont_write_bytecode = True

import pen_speed as ps


def read_unique(path: Path) -> list[str]:
    return ps.unique_han("\n".join(ps.normalized_lines(path)))


def subset(args) -> None:
    chars = read_unique(args.input.resolve())
    target = args.dest.resolve()
    if target.exists() and any(target.rglob("*.npz")):
        raise SystemExit("refuse to overwrite a non-empty test cache")
    target.mkdir(parents=True, exist_ok=True)
    copied = []
    for char in chars[:args.unique]:
        key = ps.cache_key_hash(char, args.seed, args.variant, args.temperature)
        source = ps.cache_entry_path(args.source.resolve(), key)
        if not source.is_file():
            raise SystemExit("source entry missing for " + char)
        destination = ps.cache_entry_path(target, key)
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, destination)
        copied.append({"char": char, "keyHash": key, "bytes": destination.stat().st_size})
    result = {"operation": "subset", "input": str(args.input), "sourceCache": str(args.source),
              "destCache": str(target), "uniqueChars": len(chars), "copied": len(copied),
              "seed": args.seed, "variant": args.variant, "temperature": args.temperature,
              "entries": copied}
    args.out.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"copied": len(copied), "dest": str(target), "bytes": sum(item["bytes"] for item in copied)}))


def corrupt(args) -> None:
    cache = args.cache_dir.resolve()
    key = ps.cache_key_hash(args.char, args.seed, args.variant, args.temperature)
    path = ps.cache_entry_path(cache, key)
    if not path.is_file():
        raise SystemExit("refuse: no existing entry to corrupt for " + args.char)
    original = path.stat().st_size
    path.write_bytes(b"QC-R14-CORRUPT-CACHE-TEST\n")
    result = {"operation": "corrupt", "cacheDir": str(cache), "char": args.char,
              "keyHash": key, "originalBytes": original, "newBytes": path.stat().st_size}
    args.out.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"corrupted": args.char, "keyHash": key}))


def invariants(args) -> None:
    cache = args.cache_dir.resolve()
    chars = read_unique(args.input.resolve())
    conditions = {
        "cacheFormat": {"cache_format": "pencache-r14-old-version"},
        "checkpointSha256": {"checkpoint_sha256": "0" * 64},
        "glyphSha256": {"glyph_sha256": "0" * 64},
        "style": {"style": "another-style"},
        "temperature": {"temperature": 0.8},
        "seed": {"seed": args.seed + 1},
        "variant": {"variant": args.variant + 1},
    }
    result = {"operation": "key-invariants", "cacheDir": str(cache), "uniqueChars": len(chars),
              "baselineSeed": args.seed, "baselineVariant": args.variant,
              "baselineTemperature": args.temperature, "conditions": {}}
    original_hits = 0
    for char in chars:
        key = ps.cache_key_hash(char, args.seed, args.variant, args.temperature)
        if ps.cache_entry_path(cache, key).is_file():
            original_hits += 1
    result["baselineKeysPresent"] = original_hits
    all_miss = True
    for name, change in conditions.items():
        missing = 0
        for char in chars:
            key = ps.cache_key_hash(char, change.get("seed", args.seed),
                                    change.get("variant", args.variant),
                                    change.get("temperature", args.temperature),
                                    change.get("cache_format", ps.CACHE_FORMAT),
                                    change.get("checkpoint_sha256"),
                                    change.get("glyph_sha256"),
                                    change.get("style", ps.STYLE))
            if not ps.cache_entry_path(cache, key).is_file():
                missing += 1
        result["conditions"][name] = {"missingKeys": missing, "total": len(chars)}
        all_miss = all_miss and missing == len(chars)
    result["allBaselineKeysPresent"] = original_hits == len(chars)
    result["allChangedConditionsMiss"] = all_miss
    args.out.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"baselinePresent": original_hits, "unique": len(chars),
                      "allChangedConditionsMiss": all_miss}))
    if not result["allBaselineKeysPresent"] or not all_miss:
        raise SystemExit(1)


def main():
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="command", required=True)
    check = sub.add_parser("subset")
    check.add_argument("--input", type=Path, required=True)
    check.add_argument("--source", type=Path, required=True)
    check.add_argument("--dest", type=Path, required=True)
    check.add_argument("--unique", type=int, required=True)
    check.add_argument("--seed", type=int, default=0)
    check.add_argument("--variant", type=int, default=0)
    check.add_argument("--temperature", type=float, default=0.7)
    check.add_argument("--out", type=Path, required=True)
    check.set_defaults(function=subset)
    bad = sub.add_parser("corrupt")
    bad.add_argument("--cache-dir", type=Path, required=True)
    bad.add_argument("--char", required=True)
    bad.add_argument("--seed", type=int, default=0)
    bad.add_argument("--variant", type=int, default=0)
    bad.add_argument("--temperature", type=float, default=0.7)
    bad.add_argument("--out", type=Path, required=True)
    bad.set_defaults(function=corrupt)
    probe = sub.add_parser("invariants")
    probe.add_argument("--input", type=Path, required=True)
    probe.add_argument("--cache-dir", type=Path, required=True)
    probe.add_argument("--seed", type=int, default=0)
    probe.add_argument("--variant", type=int, default=0)
    probe.add_argument("--temperature", type=float, default=0.7)
    probe.add_argument("--out", type=Path, required=True)
    probe.set_defaults(function=invariants)
    args = parser.parse_args()
    args.function(args)


if __name__ == "__main__":
    main()
