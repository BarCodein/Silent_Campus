"""Copy and crop local evidence into the ignored report assets directory."""

import hashlib
import json
import re
import shutil
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round13/E/run-001"
ASSETS = RUN / "report/assets"
MANIFEST = []


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def dimensions(path):
    path = Path(path)
    if path.suffix.lower() == ".svg":
        head = path.read_text(encoding="utf-8")[:1000]
        width = re.search(r'\bwidth="([\d.]+)"', head)
        height = re.search(r'\bheight="([\d.]+)"', head)
        return (
            float(width.group(1)) if width else None,
            float(height.group(1)) if height else None,
        )
    with Image.open(path) as image:
        return image.size


def record(name, source, note, crop_box=None, kind="copy"):
    asset = ASSETS / name
    width, height = dimensions(asset)
    MANIFEST.append({
        "asset": f"assets/{name}",
        "source": str(Path(source).resolve().relative_to(ROOT)).replace("\\", "/"),
        "kind": kind,
        "note": note,
        "crop_box": list(crop_box) if crop_box else None,
        "width": width,
        "height": height,
        "bytes": asset.stat().st_size,
        "sha256": sha256(asset),
    })


def copy(source, name, note):
    target = ASSETS / name
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)
    record(name, source, note)
    return target


def preview(source, name, width, note):
    target = ASSETS / name
    target.parent.mkdir(parents=True, exist_ok=True)
    with Image.open(source) as image:
        rgb = image.convert("RGB")
        height = round(rgb.height * width / rgb.width)
        rgb.resize((width, height), Image.Resampling.LANCZOS).save(target, "JPEG", quality=88, optimize=True)
    record(name, source, note, kind="preview")
    return target


def crop(source, name, box, note):
    target = ASSETS / name
    target.parent.mkdir(parents=True, exist_ok=True)
    with Image.open(source) as image:
        image.crop(box).save(target)
    record(name, source, note, crop_box=box, kind="crop")
    return target


def ink_crop(source, name, note, pad=70, threshold=245):
    import numpy as np

    target = ASSETS / name
    target.parent.mkdir(parents=True, exist_ok=True)
    with Image.open(source) as image:
        rgb = image.convert("RGB")
        pixels = np.asarray(rgb)
        ink = pixels.min(axis=2) < threshold
        rows = np.flatnonzero(ink.any(axis=1))
        cols = np.flatnonzero(ink.any(axis=0))
        box = (
            max(0, int(cols.min()) - pad),
            max(0, int(rows.min()) - pad),
            min(rgb.width, int(cols.max()) + pad + 1),
            min(rgb.height, int(rows.max()) + pad + 1),
        )
        rgb.crop(box).save(target)
    record(name, source, note, crop_box=box, kind="ink-crop")
    return target


def main():
    ASSETS.mkdir(parents=True, exist_ok=True)
    md2 = RUN / "source/Md2Handwriting"
    hf_repo = RUN / "source/hfmath-repo"
    hf_out = RUN / "outputs/hfmath"
    md2_out = RUN / "outputs/md2handwriting"
    java_out = RUN / "outputs/java-baseline"
    mixed_out = RUN / "outputs/mixed"
    formulas = json.loads((ROOT / "tools/p0/formula-r13/inputs/unified-formulas.json").read_text(encoding="utf-8"))

    for index in ("1.1", "1.2", "1.3"):
        source = md2 / f"outputs/{index}_print_001.png"
        copy(source, f"author-md2-{index}.png", f"Md2Handwriting 作者仓库作者样例页 {index}（非本机运行）")
        preview(source, f"author-md2-{index}-preview.jpg", 1300, f"作者页 {index} 的页内缩略图")
    crop(
        md2 / "outputs/1.2_print_001.png",
        "author-md2-1.2-longrightarrow-crop.png",
        (1200, 5450, 3800, 5960),
        "作者原例 1.2 的原始像素裁切，可见 \\Longrightarrow 被画成字母 Longrightarrow",
    )

    for name, asset in (
        ("assets/matrix.svg", "author-hfmath-matrix.svg"),
        ("assets/nest-frac.svg", "author-hfmath-nest-frac.svg"),
        ("assets/int.svg", "author-hfmath-int.svg"),
        ("assets/gaussian.svg", "author-hfmath-gaussian.svg"),
        ("samples/012.svg", "author-hfmath-sample-012.svg"),
    ):
        copy(hf_repo / name, asset, f"hfmath 仓库 HEAD 作者原例 {name}")
    copy(
        RUN / "outputs/hfmath-author-repro/012.svg",
        "local-hfmath-sample-012.svg",
        "本机用 hfmath 仓库 HEAD 复现 tests.md 第 13 个输入；与作者 samples/012.svg Git blob 字节一致",
    )

    copy(
        md2_out / "cli-sample/sample_print_001.png",
        "local-md2-author-sample.png",
        "本机运行作者 sample.md，print 模式、2x，不是作者页 1.1–1.3 的同输入复现",
    )
    preview(
        md2_out / "cli-sample/sample_print_001.png",
        "local-md2-author-sample-preview.jpg",
        1300,
        "本机运行作者 sample.md 的页内缩略图",
    )
    copy(
        md2_out / "cli-unified/unified-sheet_print_001.png",
        "local-md2-unified-page.png",
        "本机运行统一公式输入 unified-sheet.md 的 Md2Handwriting 原生命名页",
    )
    preview(
        md2_out / "cli-unified/unified-sheet_print_001.png",
        "local-md2-unified-page-preview.jpg",
        1000,
        "统一公式原生页缩略图",
    )
    ink_crop(
        md2_out / "cli-unified/unified-sheet_print_001.png",
        "local-md2-unified-ink.png",
        "统一公式原生页按墨迹裁切，仅用于页内展示",
    )
    for item in formulas:
        copy(md2_out / f"{item['id']}.png", f"md2-{item['id']}.png", f"Md2Handwriting 默认字体：{item['latex']}")
    for item_id in ("x-of-t", "nested-fraction", "matrix"):
        copy(
            md2_out / f"{item_id}_system.png",
            f"md2-system-{item_id}.png",
            "Md2Handwriting 使用系统 Segoe Print 且不加载随仓库数学字体的回退运行",
        )
    for item in formulas:
        if item["id"] in {"matrix", "piecewise"}:
            continue
        copy(java_out / f"{item['id']}.png", f"java-{item['id']}.png", f"从 HEAD 的 PaperFormula 隔离调用的 Java 基线：{item['latex']}")
    for item in formulas:
        copy(hf_out / f"{item['id']}.svg", f"hfmath-{item['id']}.svg", f"hfmath 仓库 HEAD：{item['latex']}")
    for item in ("max-command", "ge-command", "bigl-command"):
        copy(
            RUN / "outputs/hfmath-failures" / f"{item}.svg",
            f"hfmath-failure-{item}.svg",
            f"hfmath 失败探针：{item}",
        )

    copy(mixed_out / "note-bimo.png", "mixed-bimo.png", "Bimo 中文行与 Md2Handwriting 公式的外部拼排页")
    copy(mixed_out / "note-pengpt.png", "mixed-pengpt.png", "PenGPT 中文行与 Md2Handwriting 公式的外部拼排页")
    for label in ("bimo", "pengpt"):
        crop(
            mixed_out / f"note-{label}.png",
            f"mixed-top-{label}.png",
            (80, 55, 1370, 820),
            "混排页上部 1:1 原始像素：标题/公式",
        )
        crop(
            mixed_out / f"note-{label}.png",
            f"mixed-bottom-{label}.png",
            (80, 1160, 1420, 1650),
            "混排页下部 1:1 原始像素：中文句/T 公式最后一句",
        )

    r11 = ROOT / "target-round11/C/runs/run-005/fonts/long-cang/physics.png"
    copy(r11, "baseline-r11-longcang.png", "第十一轮既有整页基线（非本次统一输入）")
    copy(
        ROOT / "target-round12/E/runs/run-001/report/assets/baseline-r11-longcang-crop.png",
        "baseline-r11-longcang-crop.png",
        "R12 报告中从 R11 基线保留的局部，非本次统一输入",
    )

    (RUN / "report/assets-manifest.json").write_text(
        json.dumps(MANIFEST, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(f"assets={len(MANIFEST)} dir={ASSETS}")


if __name__ == "__main__":
    main()
