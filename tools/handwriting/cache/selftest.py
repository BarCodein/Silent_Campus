#!/usr/bin/env python3
"""Focused, standard-library-only self-test for cache.store.

All generated files stay under the explicit --base directory. The base must not
exist so a failed run cannot overwrite previous evidence.
"""

from __future__ import annotations

import argparse
import copy
import hashlib
import json
import math
import os
import struct
import sys
import time
import traceback
import zlib
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from unittest import mock

sys.dont_write_bytecode = True

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import cache.store as store_module
from cache.store import Cache, CacheKeyError, canonical_key_bytes, key_digest


def display_path(path: Path) -> str:
    root = Path(__file__).resolve().parents[3]
    path = path.resolve()
    return str(path.relative_to(root)).replace("\\", "/") if path.is_relative_to(root) else str(path)


def sample_key(kind: str, payload: bytes, **overrides):
    key = {
        "schema": 1,
        "engine": "synthetic-cache-selftest",
        "engineVersion": "2027.01",
        "style": "C",
        "assetDigest": {
            "engine": hashlib.sha256(b"synthetic-engine-assets").hexdigest(),
            "font": hashlib.sha256(b"synthetic-font-assets").hexdigest(),
        },
        "seed": 0,
        "variant": 0,
        "kind": kind,
        "stablePosition": {"page": 1, "line": 2, "index": 3},
        "contentDigest": hashlib.sha256(payload).hexdigest(),
        "size": len(payload),
        "params": {"variant": 0, "width": 64, "height": 64, "format": "bytes"},
    }
    key.update(overrides)
    return key


def make_test_png(width: int, height: int, base: int) -> bytes:
    """Build a small valid RGB PNG without Pillow or any external asset."""
    rows = []
    for y in range(height):
        row = bytearray([0])
        for x in range(width):
            row.extend(((base + x * 7 + y * 3) & 255,
                        (base * 3 + x + y) & 255,
                        (base * 5 + x * 2) & 255))
        rows.append(bytes(row))
    signature = b"\x89PNG\r\n\x1a\n"

    def chunk(kind: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return signature + chunk(b"IHDR", ihdr) + chunk(b"IDAT", zlib.compress(b"".join(rows), 9)) + chunk(b"IEND", b"")


def expect(condition: bool, message: str) -> None:
    if not condition:
        raise AssertionError(message)


def expect_key_error(function) -> None:
    try:
        function()
    except CacheKeyError:
        return
    raise AssertionError("expected CacheKeyError")


def test_roundtrip_and_generic_kinds(base: Path) -> None:
    cache = Cache(base / "cache")
    samples = {
        "glyph": make_test_png(16, 16, 7),
        "formula": make_test_png(20, 12, 23),
        "line-block": make_test_png(32, 8, 41),
    }
    expect(all(data.startswith(b"\x89PNG\r\n\x1a\n") and data.endswith(b"IEND\xaeB`\x82") for data in samples.values()),
           "test blocks are valid PNG containers")
    keys = {kind: sample_key(kind, payload) for kind, payload in samples.items()}
    expect(all(cache.get(key) is None for key in keys.values()), "fresh cache must miss")
    expect(cache.stats()["misses"] == 3 and cache.hits == 0, "fresh cache counters")
    for kind in samples:
        expect(cache.put(keys[kind], samples[kind]) is None, "put must return None")
    expect(cache.stats()["writes"] == 3, "write counter")
    for kind in samples:
        expect(cache.get(keys[kind]) == samples[kind], "roundtrip bytes")
    stats = cache.stats()
    expect(stats["hits"] == 3 and stats["misses"] == 3 and stats["corrupt"] == 0, "read counters")
    expect(stats["bytesRead"] == sum(map(len, samples.values())), "bytesRead")
    expect(stats["bytesWritten"] == sum(map(len, samples.values())), "bytesWritten")

    reopened = Cache(base / "cache")
    for kind in samples:
        expect(reopened.get(keys[kind]) == samples[kind], "new instance persistence")
    expect(reopened.stats()["hits"] == 3, "new instance counters start at zero")

    other = Cache(base / "other-root")
    expect(other.get(keys["glyph"]) is None, "roots must be isolated")

    mutable = Cache(base / "bytes-like")
    source = bytearray(b"synthetic-bytearray-payload")
    byte_key = sample_key("glyph", bytes(source), params={"variant": 1, "width": 64, "height": 64})
    mutable.put(byte_key, source)
    source[0] = 0
    expect(mutable.get(byte_key) == b"synthetic-bytearray-payload", "put snapshots bytes")
    memory_key = sample_key("glyph", b"memoryview-payload", stablePosition={"page": 1, "line": 9, "index": 0})
    mutable.put(memory_key, memoryview(b"memoryview-payload"))
    expect(mutable.get(memory_key) == b"memoryview-payload", "memoryview payload")
    before = mutable.stats()
    try:
        mutable.put(sample_key("line-block", b"text-not-bytes"), "text-not-bytes")
    except TypeError:
        pass
    else:
        raise AssertionError("put must reject non-bytes")
    expect(mutable.stats() == before, "invalid data must not change counters")

    empty = sample_key("formula", b"", stablePosition={"page": 2, "line": 1, "index": 0})
    empty_cache = Cache(base / "empty-payload")
    empty_cache.put(empty, b"")
    expect(empty_cache.get(empty) == b"", "empty bytes roundtrip")


def test_key_normalization(base: Path) -> None:
    left = {
        "schema": 1,
        "engine": "engine",
        "style": "C",
        "seed": 0,
        "stablePosition": {"page": 1, "line": 2, "index": 3},
        "params": {"b": 2, "a": ["字", 1, True, None]},
    }
    right = {
        "params": {"a": ["字", 1, True, None], "b": 2},
        "stablePosition": {"index": 3, "line": 2, "page": 1},
        "seed": 0,
        "style": "C",
        "engine": "engine",
        "schema": 1,
    }
    expect(canonical_key_bytes(left) == canonical_key_bytes(right), "key order canonicalization")
    expect(key_digest(left) == key_digest(right), "digest order canonicalization")
    expect(len(key_digest(left)) == 64 and key_digest(left) == key_digest(left).lower(), "safe digest shape")
    expect(canonical_key_bytes(left) == b'{"engine":"engine","params":{"a":["\xe5\xad\x97",1,true,null],"b":2},"schema":1,"seed":0,"stablePosition":{"index":3,"line":2,"page":1},"style":"C"}', "compact UTF-8 canonical bytes")

    reordered_list = copy.deepcopy(left)
    reordered_list["params"]["a"] = [1, "字", True, None]
    expect(key_digest(reordered_list) != key_digest(left), "array order must matter")
    bool_vs_int = copy.deepcopy(left)
    bool_vs_int["seed"] = True
    numeric = copy.deepcopy(left)
    numeric["seed"] = 1
    expect(key_digest(bool_vs_int) != key_digest(numeric), "bool and int remain distinct")

    expect_key_error(lambda: canonical_key_bytes([]))
    expect_key_error(lambda: canonical_key_bytes({"x": (1, 2)}))
    expect_key_error(lambda: canonical_key_bytes({"x": {1, 2}}))
    expect_key_error(lambda: canonical_key_bytes({"x": b"bytes"}))
    expect_key_error(lambda: canonical_key_bytes({"x": float("nan")}))
    expect_key_error(lambda: canonical_key_bytes({"x": float("inf")}))
    expect_key_error(lambda: canonical_key_bytes({1: "non-string key"}))
    expect_key_error(lambda: canonical_key_bytes({"nested": {2: "non-string key"}}))
    cyclic_list = []
    cyclic_list.append(cyclic_list)
    expect_key_error(lambda: canonical_key_bytes({"cycle": cyclic_list}))
    cyclic_dict = {}
    cyclic_dict["self"] = cyclic_dict
    expect_key_error(lambda: canonical_key_bytes(cyclic_dict))
    expect_key_error(lambda: key_digest({"ok": 1, "bad": object()}))


def test_safe_filenames_and_invalidation(base: Path) -> None:
    payload = b"synthetic-safe-path-payload"
    key = sample_key("line-block", payload)
    key["stablePosition"] = {"page": 1, "line": "../../outside", "index": "汉字\\..\\x\n"}
    key["style"] = "C/../../C:\\temp"
    key["params"]["tag"] = "长" * 4096
    cache = Cache(base / "cache")
    path = cache.entry_path(key)
    expect(path.is_relative_to(cache.entries_dir), "entry must remain under entries")
    expect(path.name == cache.key_digest(key) + ".bin", "filename must be digest-based")
    expect(path.parent.name == cache.key_digest(key)[:2], "shard must be digest-based")
    expect(all(character in "0123456789abcdef" for character in path.parent.name), "shard is hex")
    cache.put(key, payload)
    expect(cache.get(key) == payload, "unsafe-looking key values remain data")
    expect(path.is_file(), "safe entry path exists")

    cache.put(sample_key("glyph", payload), payload)
    original = sample_key("glyph", payload)
    cache.put(original, payload)
    variants = []
    for field, value in (
        ("engine", "another-engine"),
        ("engineVersion", "2027.02"),
        ("style", "D"),
        ("assetDigest", {"engine": "changed", "font": "changed"}),
        ("seed", 1),
        ("variant", 1),
        ("stablePosition", {"page": 1, "line": 2, "index": 4}),
        ("contentDigest", hashlib.sha256(b"different-content").hexdigest()),
        ("size", len(payload) + 1),
        ("params", {"variant": 1, "width": 64, "height": 64, "format": "bytes"}),
        ("kind", "formula"),
    ):
        changed = copy.deepcopy(original)
        changed[field] = value
        variants.append(changed)
    expect(all(key_digest(item) != key_digest(original) for item in variants), "changed dimensions invalidate")
    expect(all(cache.get(item) is None for item in variants), "changed dimensions miss")

    try:
        Cache("   ")
    except ValueError:
        pass
    else:
        raise AssertionError("empty root must fail")
    not_dir = base / "not-a-dir"
    not_dir.write_bytes(b"x")
    try:
        Cache(not_dir)
    except NotADirectoryError:
        pass
    else:
        raise AssertionError("file root must fail")
    bad_entries = base / "bad-entries"
    bad_entries.mkdir()
    (bad_entries / "entries").write_bytes(b"x")
    try:
        Cache(bad_entries)
    except NotADirectoryError:
        pass
    else:
        raise AssertionError("file entries path must fail")


def test_corruption_is_miss_and_not_deleted(base: Path) -> None:
    cache = Cache(base / "cache")
    targets = {}
    neighbors = {}
    for index in range(7):
        payload = (f"synthetic-corruption-{index}-" * 20).encode("ascii")
        key = sample_key("glyph", payload, stablePosition={"page": 1, "line": 3, "index": index})
        targets[index] = (key, payload, cache.entry_path(key))
        cache.put(key, payload)
        neighbors[index] = (key, payload)

    def check_neighbor(except_index: int) -> None:
        healthy_key, healthy_payload = neighbors[6]
        expect(cache.get(healthy_key) == healthy_payload, "healthy neighbor must survive")

    def preserve_and_miss(index: int) -> None:
        key, _payload, path = targets[index]
        before = path.read_bytes()
        corrupt_before = cache.corrupt
        miss_before = cache.misses
        expect(cache.get(key) is None, f"corrupt {index} returns None")
        expect(cache.get(key) is None, f"repeated corrupt {index} still returns None")
        expect(path.read_bytes() == before, "get must not delete or rewrite corrupt entry")
        expect(cache.corrupt == corrupt_before + 2 and cache.misses == miss_before + 2, "corrupt counts as miss")
        check_neighbor(index)

    # 0: truncation
    key0, payload0, path0 = targets[0]
    raw = path0.read_bytes()
    path0.write_bytes(raw[:20])
    preserve_and_miss(0)
    # 1: bad magic
    key1, payload1, path1 = targets[1]
    raw = bytearray(path1.read_bytes())
    raw[0] ^= 0xFF
    path1.write_bytes(bytes(raw))
    preserve_and_miss(1)
    # 2: payload bit flip
    key2, payload2, path2 = targets[2]
    raw = bytearray(path2.read_bytes())
    raw[-1] ^= 0x01
    path2.write_bytes(bytes(raw))
    preserve_and_miss(2)
    # 3: valid envelope for another key copied over this key path
    key3, payload3, path3 = targets[3]
    path3.write_bytes(targets[4][2].read_bytes())
    preserve_and_miss(3)
    # 4: bad header format marker, same length
    key4, payload4, path4 = targets[4]
    raw = bytearray(path4.read_bytes())
    marker = b"quietcampus-cache-entry/1"
    position = raw.find(marker)
    expect(position >= 0, "entry format marker present")
    raw[position:position + 1] = b"Q"
    path4.write_bytes(bytes(raw))
    preserve_and_miss(4)
    # 5: trailing byte changes payload length
    key5, payload5, path5 = targets[5]
    path5.write_bytes(path5.read_bytes() + b"X")
    preserve_and_miss(5)
    expect(cache.stats()["corrupt"] == 12, "corrupt counter after six corrupted reads")

    # A later put replaces only the supplied corrupt key.
    replacement = b"replacement-for-corrupt-entry"
    cache.put(key0, replacement)
    expect(cache.get(key0) == replacement, "put replaces corrupt target")
    expect(cache.get(key1) is None, "other corrupt entries remain untouched")
    expect(cache.get(key2) is None and cache.get(key3) is None, "other corrupt entries retained")
    expect(cache.get(neighbors[6][0]) == neighbors[6][1], "healthy neighbor remains")
    expect(cache.stats()["corrupt"] >= 12, "corrupt counter")
    expect(cache.stats()["misses"] >= 12, "miss counter includes corrupt")


def test_atomic_cleanup(base: Path) -> None:
    cache = Cache(base / "cache")
    old = b"synthetic-old-payload"
    new = b"synthetic-new-payload"
    key = sample_key("formula", old)
    cache.put(key, old)
    path = cache.entry_path(key)
    directory = path.parent
    files_before = sorted(item.name for item in directory.iterdir())
    writes_before = cache.writes
    with mock.patch.object(store_module.os, "replace", side_effect=OSError("synthetic replace failure")):
        try:
            cache.put(key, new)
        except OSError:
            pass
        else:
            raise AssertionError("patched replace must raise")
    expect(cache.get(key) == old, "old entry survives failed publish")
    expect(cache.writes == writes_before, "failed publish does not count as a write")
    expect(sorted(item.name for item in directory.iterdir()) == files_before, "no temp file left after failed publish")
    expect(not any(name.endswith(".tmp") for name in files_before), "no pre-existing temp files")
    cache.put(key, new)
    expect(cache.get(key) == new, "successful later publish")
    expect(sorted(item.name for item in directory.iterdir()) == files_before, "no temp file left after success")


def test_thread_smoke(base: Path) -> None:
    cache = Cache(base / "cache")
    keys = []
    payloads = []
    for index in range(20):
        payload = (f"synthetic-thread-{index}-" * 30).encode("ascii")
        keys.append(sample_key("line-block", payload, stablePosition={"page": 1, "line": 4, "index": index}))
        payloads.append(payload)

    def worker(_thread_index: int) -> None:
        for key, payload in zip(keys, payloads):
            value = cache.get(key)
            if value is None:
                cache.put(key, payload)
            else:
                expect(value == payload, "thread payload consistency")

    with ThreadPoolExecutor(max_workers=8) as executor:
        list(executor.map(worker, range(8)))
    verifier = Cache(base / "cache")
    for key, payload in zip(keys, payloads):
        expect(verifier.get(key) == payload, "thread final payload")
    stats = cache.stats()
    expect(stats["hits"] + stats["misses"] == 160, "thread get count")
    expect(stats["writes"] >= 20, "thread write count")
    files = list((base / "cache" / "entries").rglob("*.bin"))
    expect(len(files) == 20, "thread entry count")
    expect(not list((base / "cache").rglob("*.tmp")), "thread temp cleanup")


TESTS = [
    ("roundtrip_and_generic_kinds", test_roundtrip_and_generic_kinds),
    ("key_normalization", test_key_normalization),
    ("safe_filenames_and_invalidation", test_safe_filenames_and_invalidation),
    ("corruption_is_miss_and_not_deleted", test_corruption_is_miss_and_not_deleted),
    ("atomic_cleanup", test_atomic_cleanup),
    ("thread_smoke", test_thread_smoke),
]


def main() -> int:
    parser = argparse.ArgumentParser(description="self-test the generic QuietCampus handwriting cache")
    parser.add_argument("--base", type=Path, required=True, help="new directory under target-round17/D for test evidence")
    args = parser.parse_args()
    started = time.perf_counter()
    passed = 0
    current = None
    try:
        args.base.mkdir(parents=True, exist_ok=False)
        for name, function in TESTS:
            current = name
            test_dir = args.base / name
            test_dir.mkdir()
            function(test_dir)
            passed += 1
            print("PASS " + name, flush=True)
        summary = {
            "status": "PASS",
            "tests": len(TESTS),
            "testsCompleted": passed,
            "base": display_path(args.base),
            "elapsedSeconds": round(time.perf_counter() - started, 4),
        }
        (args.base / "summary.json").write_text(
            json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
        )
        print(json.dumps(summary, ensure_ascii=False), flush=True)
        return 0
    except Exception as exc:
        traceback.print_exc()
        if args.base.is_dir():
            summary = {
                "status": "FAIL",
                "tests": len(TESTS),
                "testsCompleted": passed,
                "failedTest": current,
                "errorType": type(exc).__name__,
                "base": display_path(args.base),
                "elapsedSeconds": round(time.perf_counter() - started, 4),
            }
            (args.base / "summary.json").write_text(
                json.dumps(summary, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
            )
        print("FAIL status", flush=True)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
