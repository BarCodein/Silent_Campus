"""Assemble the required top-level metrics.json for the D-line experiment."""

from __future__ import annotations

import argparse
import json
from pathlib import Path


ORDER = [
    "baseline", "cold", "partial", "warm", "warm-long", "corrupt-fallback", "missing",
    "variant-pair", "variant-missing", "batch-full", "batch-single-16",
    "batch-t1", "batch-t2", "batch-t4", "concurrency",
]
REQUIRED = [
    "mode", "inputSha256", "seed", "threads", "requestedChars", "uniqueChars",
    "renderedChars", "failedChars", "cacheHits", "elapsedSeconds", "peakRssMiB", "outputBytes",
]
TIMINGS = [
    "modelLoadSeconds", "firstGenerationSeconds", "generationSeconds", "cacheLookupSeconds",
    "cacheStoreSeconds", "drawExportSeconds",
]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--run", type=Path, required=True)
    parser.add_argument("--out", type=Path)
    args = parser.parse_args()
    run = args.run.resolve()
    runs = {}
    for name in ORDER:
        path = run / name / "metrics.json"
        if path.is_file():
            runs[name] = json.loads(path.read_text(encoding="utf-8"))
    if "cold" not in runs:
        raise SystemExit("primary cold metrics missing")
    primary = runs["cold"]
    result = {key: primary.get(key) for key in REQUIRED + TIMINGS}
    for key in ("charsPerSecond", "generationCharsPerSecond", "fixtureSha256",
                "cpuSecondsUser", "cpuSecondsSystem", "cpuSecondsTotal", "cpuUtilizationPct",
                "maxProcesses", "logicalCpus", "physicalCpus", "pageSha256", "imageWidth",
                "imageHeight", "cacheEntriesBefore", "cacheEntriesAfter", "cacheBytesAfter",
                "cacheMisses", "generatedGlyphs", "corruptEntries", "missingShapeChars",
                "cacheStartedEmpty"):
        result[key] = primary.get(key)
    result.update({
        "schema": "quietcampus-pen-speed-r14/1",
        "primaryRun": "cold",
        "primaryNote": "top-level scalar fields are the cache-cold run; every experiment is under runs",
        "runs": runs,
        "cacheMainEntries": primary.get("cacheEntriesAfter"),
        "cacheMainBytes": primary.get("cacheBytesAfter"),
        "logicalCpus": primary.get("logicalCpus"),
        "physicalCpus": primary.get("physicalCpus"),
        "inputFixture": "tools/p0/pen-speed-r14/inputs/five-lines.txt",
        "metricsMeaning": {
            "charsPerSecond": "renderedChars / outer subprocess wall",
            "cacheHits": "occurrences served from a valid cache or in-run memory reuse, not new inference",
            "generatedGlyphs": "actual model-generated glyphs; each new unique key is counted once",
            "failedChars": "requested Han characters not drawn, including missing shapes/keys; never silently dropped",
        },
    })
    output = args.out or (run / "metrics.json")
    output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"runs": len(runs), "primary": primary.get("mode"), "output": str(output)},
                     ensure_ascii=False))


if __name__ == "__main__":
    main()
