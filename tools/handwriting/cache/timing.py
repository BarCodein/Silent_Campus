#!/usr/bin/env python3
"""Separate-process timing entry for the generic handwriting cache.

This is a synthetic cache-block measurement, not a C engine render benchmark.
It creates a fixed workload of glyph, formula and line-block byte payloads, then
runs cold, warm and tail-edit phases in three new Python processes sharing only
the explicit work/cache directory. The parent records process wall time and, when
psutil is available, process-tree peak RSS.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import subprocess
import sys
import time
from pathlib import Path

PROCESS_START = time.perf_counter()

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from cache.store import Cache

try:
    import psutil
except ImportError:
    psutil = None

REPO = Path(__file__).resolve().parents[3]
ENGINE = "quietcampus-cache-benchmark/synthetic"
ENGINE_VERSION = "1"
ASSET_DIGEST = hashlib.sha256(b"quietcampus-synthetic-cache-benchmark-assets-v1").hexdigest()
GLYPH_BLOCKS = 60
FORMULA_BLOCKS = 9
LINE_BLOCKS = 12
EDIT_TAIL = 3
TOTAL_BLOCKS = GLYPH_BLOCKS + FORMULA_BLOCKS + LINE_BLOCKS
GLYPH_TEXT = "简谐运动质点沿水平直线经过平衡位置时速率最大加速度方向与位移相反周期质量劲度系数决定计算检验"
PHASES = ("cold", "warm", "edit")


def display_path(path: Path) -> str:
    path = path.resolve()
    return str(path.relative_to(REPO)).replace("\\", "/") if path.is_relative_to(REPO) else str(path)


def _sha256_text(text: str) -> str:
    return hashlib.sha256(text.encode("utf-8")).hexdigest()


def _block_specs(edited: bool, seed: int, style: str) -> list[dict]:
    specs: list[dict] = []
    for index in range(GLYPH_BLOCKS):
        character = GLYPH_TEXT[index % len(GLYPH_TEXT)]
        variant = index % 2
        position = {"page": 1, "line": index // 12 + 1, "index": index % 12}
        content_digest = _sha256_text(f"glyph-source|{character}|{variant}")
        size = 1024 + (index % 5) * 256
        params = {
            "character": character,
            "variant": variant,
            "width": 128,
            "height": 128,
            "format": "rgba-png",
        }
        key = {
            "schema": 1,
            "engine": ENGINE,
            "engineVersion": ENGINE_VERSION,
            "style": style,
            "assetDigest": {"engine": ASSET_DIGEST},
            "seed": seed,
            "variant": variant,
            "kind": "glyph",
            "stablePosition": position,
            "contentDigest": content_digest,
            "size": size,
            "params": params,
        }
        specs.append({"label": f"glyph-{index:03d}", "kind": "glyph", "key": key,
                      "size": size, "contentDigest": content_digest})
    for index in range(FORMULA_BLOCKS):
        position = {"page": 2, "line": index + 1, "index": 0}
        content_digest = _sha256_text(f"formula-source|{index:02d}")
        size = 4096 + (index % 3) * 512
        key = {
            "schema": 1,
            "engine": ENGINE,
            "engineVersion": ENGINE_VERSION,
            "style": style,
            "assetDigest": {"engine": ASSET_DIGEST},
            "seed": seed,
            "variant": 0,
            "kind": "formula",
            "stablePosition": position,
            "contentDigest": content_digest,
            "size": size,
            "params": {"width": 512, "height": 256, "format": "png"},
        }
        specs.append({"label": f"formula-{index:02d}", "kind": "formula", "key": key,
                      "size": size, "contentDigest": content_digest})
    for index in range(LINE_BLOCKS):
        changed = edited and index >= LINE_BLOCKS - EDIT_TAIL
        version = "edited" if changed else "original"
        position = {"page": 1, "line": index + 1, "index": 0}
        content_digest = _sha256_text(f"line-block-source|{index:02d}|{version}")
        size = 8192 + (index % 4) * 512
        key = {
            "schema": 1,
            "engine": ENGINE,
            "engineVersion": ENGINE_VERSION,
            "style": style,
            "assetDigest": {"engine": ASSET_DIGEST},
            "seed": seed,
            "variant": 0,
            "kind": "line-block",
            "stablePosition": position,
            "contentDigest": content_digest,
            "size": size,
            "params": {"width": 1296, "height": 160, "format": "png"},
        }
        specs.append({"label": f"line-block-{index:02d}", "kind": "line-block", "key": key,
                      "size": size, "contentDigest": content_digest})
    if len(specs) != TOTAL_BLOCKS:
        raise AssertionError("unexpected synthetic workload size")
    return specs


def _payload(spec: dict) -> bytes:
    seed = hashlib.sha256(
        (ENGINE + "|" + ENGINE_VERSION + "|" + spec["label"] + "|" +
         spec["contentDigest"] + "|" + str(spec["size"])).encode("utf-8")
    ).digest()
    prefix = ("QC-CACHE-BENCHMARK-BLOCK/1|" + spec["kind"] + "|" + spec["label"] + "|").encode("ascii")
    repeats = (max(1, spec["size"] - len(prefix)) + len(seed) - 1) // len(seed)
    return (prefix + seed * repeats)[:spec["size"]]


def _cache_usage(cache: Cache) -> tuple[int, int]:
    entries_dir = cache.entries_dir
    if not entries_dir.is_dir():
        return 0, 0
    files = list(entries_dir.rglob("*.bin"))
    return len(files), sum(path.stat().st_size for path in files)


def _write_json_atomic(path: Path, value: dict) -> None:
    temporary = path.with_name("." + path.name + ".tmp-" + str(os.getpid()))
    try:
        temporary.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        os.replace(temporary, path)
    finally:
        try:
            temporary.unlink(missing_ok=True)
        except OSError:
            pass


def run_worker(work: Path, phase: str, seed: int, style: str) -> int:
    if not work.is_dir():
        raise RuntimeError("worker work directory is missing")
    cache = Cache(work / "cache")
    specs = _block_specs(edited=phase == "edit", seed=seed, style=style)
    loop_started = time.perf_counter()
    for spec in specs:
        payload = cache.get(spec["key"])
        if payload is None:
            cache.put(spec["key"], _payload(spec))
    loop_seconds = time.perf_counter() - loop_started
    stats = cache.stats()
    expected = {
        "cold": {"hits": 0, "misses": TOTAL_BLOCKS, "writes": TOTAL_BLOCKS},
        "warm": {"hits": TOTAL_BLOCKS, "misses": 0, "writes": 0},
        "edit": {"hits": TOTAL_BLOCKS - EDIT_TAIL, "misses": EDIT_TAIL, "writes": EDIT_TAIL},
    }[phase]
    entries, cache_bytes = _cache_usage(cache)
    result = {
        "schema": "quietcampus-cache-benchmark-worker/1",
        "phase": phase,
        "engine": ENGINE,
        "engineVersion": ENGINE_VERSION,
        "seed": seed,
        "style": style,
        "workload": {
            "glyphBlocks": GLYPH_BLOCKS,
            "formulaBlocks": FORMULA_BLOCKS,
            "lineBlocks": LINE_BLOCKS,
            "editTail": EDIT_TAIL,
            "totalBlocks": TOTAL_BLOCKS,
        },
        "expected": expected,
        "stats": stats,
        "semanticsOk": all(stats[name] == value for name, value in expected.items()),
        "cacheEntries": entries,
        "cacheBytes": cache_bytes,
        "loopSeconds": round(loop_seconds, 6),
        "scriptSeconds": round(time.perf_counter() - PROCESS_START, 6),
        "modelLoaded": False,
        "note": "synthetic generic cache-block workload; not a C engine render benchmark",
    }
    _write_json_atomic(work / (phase + "-worker.json"), result)
    print(json.dumps({
        "phase": phase,
        "stats": stats,
        "cacheEntries": entries,
        "cacheBytes": cache_bytes,
        "semanticsOk": result["semanticsOk"],
    }, ensure_ascii=False))
    return 0 if result["semanticsOk"] else 2


def _run_logged(command: list[str], stdout_path: Path, stderr_path: Path) -> dict:
    started = time.perf_counter()
    peak_rss = 0
    peak_processes = 0
    with stdout_path.open("wb") as stdout, stderr_path.open("wb") as stderr:
        if psutil is not None:
            process = psutil.Popen(command, stdout=stdout, stderr=stderr)
            while process.poll() is None:
                try:
                    members = [process, *process.children(recursive=True)]
                except psutil.Error:
                    members = [process]
                rss = 0
                for member in members:
                    try:
                        rss += member.memory_info().rss
                    except psutil.Error:
                        pass
                peak_rss = max(peak_rss, rss)
                peak_processes = max(peak_processes, len(members))
                time.sleep(0.01)
            code = process.wait()
        else:
            process = subprocess.Popen(command, stdout=stdout, stderr=stderr)
            code = process.wait()
    elapsed = time.perf_counter() - started
    return {
        "exitCode": code,
        "processWallSeconds": round(elapsed, 6),
        "peakRssMiB": round(peak_rss / (1024 * 1024), 2) if peak_rss else None,
        "maxProcesses": peak_processes if psutil is not None else None,
    }


def _read_worker_result(path: Path) -> dict:
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as exc:
        raise RuntimeError("worker result is missing or invalid: " + type(exc).__name__) from None


def run_parent(work: Path, seed: int, style: str) -> int:
    if work.exists():
        raise RuntimeError("timing work directory already exists; use a new path")
    work.mkdir(parents=True, exist_ok=False)
    script = Path(__file__).resolve()
    phases = []
    for phase in PHASES:
        stdout_path = work / (phase + "-stdout.log")
        stderr_path = work / (phase + "-stderr.log")
        worker_path = work / (phase + "-worker.json")
        command = [
            sys.executable, str(script), "--worker", "--work", str(work),
            "--phase", phase, "--seed", str(seed), "--style", style,
        ]
        process = _run_logged(command, stdout_path, stderr_path)
        worker = _read_worker_result(worker_path)
        if process["exitCode"] != 0 or not worker.get("semanticsOk"):
            summary = {
                "status": "FAIL",
                "phase": phase,
                "process": process,
                "worker": worker,
                "stdout": display_path(stdout_path),
                "stderr": display_path(stderr_path),
            }
            _write_json_atomic(work / "timing.json", summary)
            print(json.dumps(summary, ensure_ascii=False))
            return 1
        startup_overhead = max(0.0, process["processWallSeconds"] - float(worker["scriptSeconds"]))
        phases.append({
            "phase": phase,
            "processWallSeconds": process["processWallSeconds"],
            "peakRssMiB": process["peakRssMiB"],
            "maxProcesses": process["maxProcesses"],
            "scriptSeconds": worker["scriptSeconds"],
            "processOverheadSeconds": round(startup_overhead, 6),
            "loopSeconds": worker["loopSeconds"],
            "stats": worker["stats"],
            "expected": worker["expected"],
            "semanticsOk": worker["semanticsOk"],
            "cacheEntries": worker["cacheEntries"],
            "cacheBytes": worker["cacheBytes"],
            "workerResult": display_path(worker_path),
            "stdout": display_path(stdout_path),
            "stderr": display_path(stderr_path),
        })
    by_phase = {item["phase"]: item for item in phases}
    summary = {
        "schema": "quietcampus-cache-benchmark/1",
        "status": "PASS",
        "work": display_path(work),
        "cacheRoot": display_path(work / "cache"),
        "seed": seed,
        "style": style,
        "workload": {
            "glyphBlocks": GLYPH_BLOCKS,
            "formulaBlocks": FORMULA_BLOCKS,
            "lineBlocks": LINE_BLOCKS,
            "editTail": EDIT_TAIL,
            "totalBlocks": TOTAL_BLOCKS,
        },
        "process": "three independent Python child processes, one per phase",
        "measurement": "outer process wall; scriptSeconds from worker entry; optional psutil process-tree RSS sampled every 10 ms",
        "phases": phases,
        "increment": {
            "coldWrites": by_phase["cold"]["stats"]["writes"],
            "warmHits": by_phase["warm"]["stats"]["hits"],
            "warmWrites": by_phase["warm"]["stats"]["writes"],
            "editHits": by_phase["edit"]["stats"]["hits"],
            "editNewWrites": by_phase["edit"]["stats"]["writes"],
            "unchangedBlocks": TOTAL_BLOCKS - EDIT_TAIL,
            "editedBlocks": EDIT_TAIL,
            "entriesAfterColdWarmEdit": [
                by_phase["cold"]["cacheEntries"],
                by_phase["warm"]["cacheEntries"],
                by_phase["edit"]["cacheEntries"],
            ],
        },
        "note": "Synthetic cache-block measurement only; it does not render glyphs/formulas and is not a C engine end-to-end result.",
    }
    _write_json_atomic(work / "timing.json", summary)
    print(json.dumps({
        "status": summary["status"],
        "work": summary["work"],
        "phases": {item["phase"]: {
            "processWallSeconds": item["processWallSeconds"],
            "peakRssMiB": item["peakRssMiB"],
            "hits": item["stats"]["hits"],
            "misses": item["stats"]["misses"],
            "writes": item["stats"]["writes"],
            "cacheEntries": item["cacheEntries"],
            "cacheBytes": item["cacheBytes"],
        } for item in phases},
        "increment": summary["increment"],
    }, ensure_ascii=False))
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description="timing entry for the generic QuietCampus handwriting cache")
    parser.add_argument("--work", type=Path, required=True, help="new output/cache directory")
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--style", default="C")
    parser.add_argument("--worker", action="store_true", help=argparse.SUPPRESS)
    parser.add_argument("--phase", choices=PHASES, help=argparse.SUPPRESS)
    args = parser.parse_args()
    try:
        if args.worker:
            if args.phase is None:
                raise RuntimeError("--phase is required with --worker")
            return run_worker(args.work, args.phase, args.seed, args.style)
        return run_parent(args.work, args.seed, args.style)
    except Exception as exc:
        print("cache timing: " + type(exc).__name__ + ": " + str(exc), file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
