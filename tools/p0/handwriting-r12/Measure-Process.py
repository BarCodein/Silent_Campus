"""Run one local command and record wall time plus sampled peak RSS."""

import argparse
import json
import subprocess
import time
from pathlib import Path

import psutil


def memory_tree(process):
    total = 0
    try:
        total += process.memory_info().rss
        for child in process.children(recursive=True):
            try:
                total += child.memory_info().rss
            except psutil.Error:
                pass
    except psutil.Error:
        pass
    return total


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--log", type=Path, required=True)
    parser.add_argument("--cwd", type=Path)
    parser.add_argument("--stdout", type=Path)
    parser.add_argument("--stderr", type=Path)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    command = args.command
    if command and command[0] == "--":
        command = command[1:]
    if not command:
        parser.error("missing command")

    for stream in (args.stdout, args.stderr, args.log):
        if stream is not None:
            stream.parent.mkdir(parents=True, exist_ok=True)

    stdout = args.stdout.open("wb") if args.stdout else subprocess.DEVNULL
    stderr = args.stderr.open("wb") if args.stderr else subprocess.DEVNULL
    started = time.perf_counter()
    process = subprocess.Popen(command, cwd=args.cwd, stdout=stdout, stderr=stderr)
    watcher = psutil.Process(process.pid)
    peak = 0
    try:
        while process.poll() is None:
            peak = max(peak, memory_tree(watcher))
            time.sleep(0.01)
        code = process.wait()
        time.sleep(0.05)
        peak = max(peak, memory_tree(watcher))
    finally:
        if args.stdout:
            stdout.close()
        if args.stderr:
            stderr.close()
    elapsed = time.perf_counter() - started
    record = {
        "command": command,
        "cwd": str(args.cwd) if args.cwd else None,
        "exit_code": code,
        "wall_seconds": round(elapsed, 3),
        "peak_rss_mib": round(peak / (1024 * 1024), 1),
    }
    args.log.write_text(json.dumps(record, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(record, ensure_ascii=False))
    raise SystemExit(code)


if __name__ == "__main__":
    main()
