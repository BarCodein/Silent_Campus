"""Run the complete D-line fixture experiment into a new target-round14/D run directory.

This script starts only ordinary short-lived Python worker processes. It uses the old
venv read-only, never downloads, and refuses to overwrite an existing run directory.
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
FIXED = HERE / "inputs/five-lines.txt"
VARIANT = HERE / "inputs/variant-repeat.txt"
PYTHON = ROOT / "target-round12/E/venv/Scripts/python.exe"
MISSING_HAN = "鼀"


def environment(threads: int) -> dict[str, str]:
    env = dict(os.environ)
    env.update({
        "PYTHONDONTWRITEBYTECODE": "1",
        "PYTHONUTF8": "1",
        "PYTHONNOUSERSITE": "1",
        "HF_HUB_OFFLINE": "1",
        "TRANSFORMERS_OFFLINE": "1",
        "OMP_NUM_THREADS": str(threads),
        "MKL_NUM_THREADS": str(threads),
    })
    return env


def execute(command: list[str], env: dict[str, str], label: str) -> None:
    print("RUN " + label, flush=True)
    result = subprocess.run(command, cwd=ROOT, env=env)
    if result.returncode != 0:
        raise SystemExit(label + " failed: " + str(result.returncode))


def measured(run: Path, name: str, label: str, mode: str, input_path: Path, extras: list[str],
             threads: int = 4, cache: str | None = None) -> None:
    out = run / name
    phase = out / "phase.json"
    command = [
        str(PYTHON), str(HERE / "measure_run.py"),
        "--phase", str(phase), "--metrics", str(out / "metrics.json"),
        "--stdout", str(out / "stdout.log"), "--stderr", str(out / "stderr.log"), "--",
        str(PYTHON), str(HERE / "pen_speed.py"), "--mode", mode, "--label", label,
        "--input", str(input_path), "--out", str(out), "--phase", str(phase),
        "--threads", str(threads),
    ]
    if cache is not None:
        command += ["--cache-dir", str(run / cache)]
    command += extras
    execute(command, environment(threads), label)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--run", type=Path, default=ROOT / "target-round14/D/run-002")
    args = parser.parse_args()
    run = args.run.resolve()
    if run.exists():
        raise SystemExit("refuse to overwrite existing run: " + str(run))
    if not PYTHON.is_file():
        raise SystemExit("local venv Python missing")
    run.mkdir(parents=True)
    started = time.time()
    env4 = environment(4)
    print("run=" + str(run), flush=True)

    measured(run, "baseline", "baseline", "baseline", FIXED,
             ["--seed", "0", "--temperature", "0.7", "--repeats", "1"], 4)
    measured(run, "cold", "cache-cold", "cache", FIXED, ["--allow-generate", "--repeats", "1"], 4, "cache-main")

    execute([str(PYTHON), str(HERE / "cache_tools.py"), "invariants", "--input", str(FIXED),
             "--cache-dir", str(run / "cache-main"), "--out", str(run / "cache-invariants.json")],
            env4, "cache-key-invariants")
    execute([str(PYTHON), str(HERE / "cache_tools.py"), "subset", "--input", str(FIXED),
             "--source", str(run / "cache-main"), "--dest", str(run / "cache-partial"), "--unique", "20",
             "--out", str(run / "cache-subset.json")], env4, "cache-partial-subset")
    shutil.copytree(run / "cache-main", run / "cache-corrupt")
    execute([str(PYTHON), str(HERE / "cache_tools.py"), "corrupt", "--cache-dir", str(run / "cache-corrupt"),
             "--char", "简", "--out", str(run / "cache-corrupt.json")], env4, "cache-corrupt-one-entry")

    measured(run, "warm", "warm-reopen", "cache", FIXED, ["--repeats", "1"], 4, "cache-main")
    measured(run, "warm-long", "warm-long", "cache", FIXED, ["--repeats", "3"], 4, "cache-main")
    measured(run, "partial", "cache-partial", "cache", FIXED, ["--allow-generate", "--repeats", "1"], 4, "cache-partial")
    measured(run, "corrupt-fallback", "corrupt-fallback", "cache", FIXED, ["--allow-generate", "--repeats", "1"],
             4, "cache-corrupt")

    lines = FIXED.read_text(encoding="utf-8").splitlines()
    missing = run / "missing-input.txt"
    missing.write_text("\n".join([lines[0] + MISSING_HAN, *lines[1:]]) + "\n", encoding="utf-8")
    measured(run, "missing", "missing-glyph", "cache", missing, ["--allow-generate"], 4, "cache-main")

    measured(run, "variant-pair", "variant-pair", "cache", VARIANT,
             ["--variant-seeds", "0,1", "--allow-generate"], 4, "cache-variant")
    measured(run, "variant-missing", "variant-missing-strict", "cache", VARIANT,
             ["--variant-seeds", "0,1,2"], 4, "cache-variant")

    measured(run, "batch-full", "batch-full", "batch", FIXED,
             ["--batch-size", "8", "--limit", "40", "--char-start", "0"], 4)
    measured(run, "batch-single-16", "batch-single-16", "batch", FIXED,
             ["--batch-size", "8", "--limit", "16", "--char-start", "0"], 4)
    for threads in (1, 2, 4):
        measured(run, "batch-t" + str(threads), "batch-t" + str(threads), "batch", FIXED,
                 ["--batch-size", "8", "--limit", "8", "--char-start", "0"], threads)
    measured(run, "concurrency", "concurrent-2x2", "concurrency", FIXED,
             ["--limit", "16", "--processes", "2", "--threads-per-child", "2", "--batch-size", "8"], 4)

    execute([str(PYTHON), str(HERE / "assemble_metrics.py"), "--run", str(run)],
            env4, "assemble-metrics")
    elapsed = time.time() - started
    print("RUN_FIXTURE_OK seconds=" + str(round(elapsed, 2)), flush=True)


if __name__ == "__main__":
    main()
