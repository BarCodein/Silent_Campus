"""Run one D-line process tree and add wall, CPU, peak RSS and exit status.

The child writes a phase JSON with its own phase timings and counts. This wrapper samples
psutil process-tree RSS/CPU, then writes the final metrics.json. It never downloads,
changes system settings, starts a service, or modifies the child's source/output files.
"""

import argparse
import json
import time
from pathlib import Path

import psutil


def tree(process):
    try:
        return [process, *process.children(recursive=True)]
    except psutil.Error:
        return [process]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--phase", type=Path, required=True)
    parser.add_argument("--metrics", type=Path, required=True)
    parser.add_argument("--stdout", type=Path)
    parser.add_argument("--stderr", type=Path)
    parser.add_argument("--cwd", type=Path)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    command = args.command[1:] if args.command[:1] == ["--"] else args.command
    if not command:
        parser.error("missing command")
    for path in (args.phase, args.metrics, args.stdout, args.stderr):
        if path is not None:
            path.parent.mkdir(parents=True, exist_ok=True)
    stdout = args.stdout.open("wb") if args.stdout else None
    stderr = args.stderr.open("wb") if args.stderr else None
    started = time.perf_counter()
    process = None
    peak = 0
    max_processes = 0
    seen = {}
    code = None
    try:
        process = psutil.Popen(command, cwd=args.cwd,
                               stdout=stdout if stdout else None,
                               stderr=stderr if stderr else None)
        while process.poll() is None:
            members = tree(process)
            max_processes = max(max_processes, len(members))
            rss = 0
            for member in members:
                try:
                    rss += member.memory_info().rss
                    cpu = member.cpu_times()
                    seen[member.pid] = (float(cpu.user), float(cpu.system))
                except psutil.Error:
                    pass
            peak = max(peak, rss)
            time.sleep(0.02)
        code = process.wait()
        elapsed = time.perf_counter() - started
    finally:
        if stdout:
            stdout.close()
        if stderr:
            stderr.close()
        if code is None and process is not None:
            try:
                process.kill()
                process.wait(timeout=5)
            except (psutil.Error, psutil.TimeoutExpired):
                pass
    cpu_user = sum(value[0] for value in seen.values())
    cpu_system = sum(value[1] for value in seen.values())
    phase = {}
    if args.phase.exists():
        try:
            phase = json.loads(args.phase.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            phase = {"phaseReadError": True}
    result = dict(phase)
    result.update({
        "exitCode": code,
        "processWallSeconds": round(elapsed, 3),
        "elapsedSeconds": round(elapsed, 3),
        "peakRssMiB": round(peak / (1024 * 1024), 2),
        "cpuSecondsUser": round(cpu_user, 3),
        "cpuSecondsSystem": round(cpu_system, 3),
        "cpuSecondsTotal": round(cpu_user + cpu_system, 3),
        "cpuUtilizationPct": round(100 * (cpu_user + cpu_system) / elapsed, 1) if elapsed else None,
        "maxProcesses": max_processes,
        "logicalCpus": psutil.cpu_count(logical=True),
        "physicalCpus": psutil.cpu_count(logical=False),
        "measurementMethod": "psutil process-tree RSS/CPU sampled every 0.02 s; wall is outer subprocess wall",
    })
    rendered = result.get("renderedChars")
    generated = result.get("generatedGlyphs")
    generation_seconds = result.get("generationSeconds")
    if isinstance(rendered, int) and elapsed > 0:
        result["charsPerSecond"] = round(rendered / elapsed, 3)
    if isinstance(generated, int) and isinstance(generation_seconds, (int, float)) and generation_seconds > 0:
        result["generationCharsPerSecond"] = round(generated / generation_seconds, 3)
    args.metrics.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({key: result.get(key) for key in (
        "mode", "exitCode", "elapsedSeconds", "peakRssMiB", "cpuSecondsTotal",
        "cpuUtilizationPct", "requestedChars", "renderedChars", "failedChars",
        "generatedGlyphs", "cacheHits", "charsPerSecond") if key in result}, ensure_ascii=False))
    raise SystemExit(code)


if __name__ == "__main__":
    main()
