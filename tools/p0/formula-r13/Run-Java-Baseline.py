"""Compile the unchanged PaperFormula from HEAD with a harness in an ignored directory."""

import argparse
import hashlib
import json
import subprocess
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round13/E/run-001"
SOURCE_PATH = "desktop/src/main/java/org/quietcampus/desktop/PaperFormula.java"


def sha256(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest().upper()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--input", type=Path, default=ROOT / "tools/p0/formula-r13/inputs/unified-formulas.json")
    parser.add_argument("--work", type=Path, default=RUN / "baseline-java")
    parser.add_argument("--out", type=Path, default=RUN / "outputs/java-baseline")
    parser.add_argument("--size", type=int, default=96)
    args = parser.parse_args()
    work = args.work.resolve()
    out_dir = args.out.resolve()
    src_dir = work / "src/org/quietcampus/desktop"
    classes = work / "classes"
    src_dir.mkdir(parents=True, exist_ok=True)
    out_dir.mkdir(parents=True, exist_ok=True)
    classes.mkdir(parents=True, exist_ok=True)

    source_file = src_dir / "PaperFormula.java"
    source_bytes = subprocess.check_output(["git", "-C", str(ROOT), "show", f"HEAD:{SOURCE_PATH}"])
    source_file.write_bytes(source_bytes)
    harness = Path(__file__).resolve().parent / "java/org/quietcampus/desktop/FormulaBaseline.java"
    harness_target = src_dir / "FormulaBaseline.java"
    harness_target.write_bytes(harness.read_bytes())

    items = json.loads(args.input.read_text(encoding="utf-8"))
    tsv = work / "unified-formulas.tsv"
    tsv.write_text("".join(f"{item['id']}\t{item['latex']}\n" for item in items), encoding="utf-8")
    status = work / "status.tsv"
    started = time.perf_counter()
    javac = subprocess.run(
        ["javac", "-encoding", "UTF-8", "-d", str(classes), str(source_file), str(harness_target)],
        cwd=ROOT, capture_output=True, text=True,
    )
    if javac.returncode != 0:
        raise SystemExit(f"javac failed:\n{javac.stdout}\n{javac.stderr}")
    java = subprocess.run(
        ["java", "-Djava.awt.headless=true", "-cp", str(classes),
         "org.quietcampus.desktop.FormulaBaseline", str(tsv), str(out_dir), str(args.size), str(status)],
        cwd=ROOT, capture_output=True, text=True,
    )
    if java.returncode != 0:
        raise SystemExit(f"java failed:\n{java.stdout}\n{java.stderr}")
    rows = {}
    for line in status.read_text(encoding="utf-8").splitlines():
        parts = line.split("\t")
        rows[parts[0]] = {
            "ok": parts[1] == "true",
            "width": int(parts[2]) if len(parts) > 2 and parts[2] else None,
            "height": int(parts[3]) if len(parts) > 3 and parts[3] else None,
            "error": parts[4] if len(parts) > 4 and parts[4] else None,
        }
    result = {
        "renderer": "existing PaperFormula from HEAD, isolated harness",
        "source": SOURCE_PATH,
        "sourceSha256": sha256(source_file),
        "harnessSha256": sha256(harness_target),
        "input": str(args.input.resolve().relative_to(ROOT)).replace("\\", "/"),
        "inputSha256": sha256(args.input),
        "sizePx": args.size,
        "fontMode": "PaperFormula.Fonts(true) (pen order)",
        "command": "java -Djava.awt.headless=true -cp <classes> org.quietcampus.desktop.FormulaBaseline <tsv> <out> <size> <status>",
        "compileMs": round((time.perf_counter() - started) * 1000, 1),
        "items": [],
    }
    for item in items:
        status_row = rows[item["id"]]
        row = {**item, **status_row, "renderMs": 0}
        if row["ok"]:
            file = out_dir / f"{item['id']}.png"
            row["file"] = str(file.relative_to(ROOT)).replace("\\", "/")
            row["sha256"] = sha256(file)
        result["items"].append(row)
    (out_dir / "meta.json").write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    for row in result["items"]:
        print(f"{row['id']}\tok={row['ok']}\t{row.get('width', '')}x{row.get('height', '')}\t{row.get('error') or ''}")


if __name__ == "__main__":
    main()
