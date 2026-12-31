"""Copy report images into the ignored report directory and make 1:1 crops."""

import hashlib
import json
import shutil
from pathlib import Path

from PIL import Image


ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round12/E/runs/run-001"
ASSETS = RUN / "report/assets"


def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(block)
    return value.hexdigest()


def copy(source, name):
    target = ASSETS / name
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, target)
    return {
        "asset": f"assets/{name}",
        "source": str(source.relative_to(ROOT)).replace("\\", "/"),
        "bytes": target.stat().st_size,
        "sha256": digest(target),
    }


def crop(source, name, box):
    target = ASSETS / name
    with Image.open(source) as image:
        cropped = image.crop(box)
        cropped.save(target, format="PNG")
        size = cropped.size
    return {
        "asset": f"assets/{name}",
        "source": str(source.relative_to(ROOT)).replace("\\", "/"),
        "crop_box": list(box),
        "width": size[0],
        "height": size[1],
        "sha256": digest(target),
    }


def main():
    ASSETS.mkdir(parents=True, exist_ok=True)
    manifest = []
    copies = [
        (RUN / "outputs/inkzi-author-readme.png", "official-inkzi.png"),
        (RUN / "outputs/inkzi/author.png", "local-inkzi-author.png"),
        (RUN / "outputs/inkzi/unified_extra.png", "local-inkzi-extra.png"),
        (RUN / "outputs/inkzi/unified_digits.png", "local-inkzi-digits.png"),
        (RUN / "outputs/inkzi/unified_page_manual.png", "local-inkzi-unified.png"),
        (RUN / "outputs/inkzi/unified_main_fallback.png", "local-inkzi-native-long.png"),
        (
            RUN
            / "outputs/bimo-author-gif/continuous.gif.bestframe.png",
            "official-bimo.png",
        ),
        (
            RUN
            / "source/extracted-bimo-f8208f/Bimo-f8208f8aa58ed1a99a95c7a542aaf267aa589859/docs/media/continuous.gif",
            "official-bimo.gif",
        ),
        (RUN / "outputs/bimo/author.png", "local-bimo-author.png"),
        (RUN / "outputs/bimo/author_approx_continuous.png", "local-bimo-author-approx.png"),
        (RUN / "outputs/bimo/unified_main.png", "local-bimo-unified.png"),
        (RUN / "outputs/bimo/unified_extra.png", "local-bimo-extra.png"),
        (RUN / "outputs/bimo/unified_digits.png", "local-bimo-digits.png"),
        (
            RUN
            / "source/extracted-pengpt-chinese-3301a4/PenGPT-Chinese-3301a43bbdb733d6afcf4a3d29294de259289cb7/docs/write_poem.png",
            "official-pengpt.png",
        ),
        (RUN / "outputs/pengpt/author.png", "local-pengpt-author.png"),
        (RUN / "outputs/pengpt/unified_sheet_w30.png", "local-pengpt-unified.png"),
        (RUN / "outputs/pengpt/stress_t1.png", "local-pengpt-stress.png"),
        (
            ROOT / "target-round8/C/runs/run-001/fonts/stkaiti/short/readback/01.png",
            "baseline-stkaiti.png",
        ),
        (
            ROOT / "target-round11/C/runs/run-005/fonts/long-cang/physics.png",
            "baseline-r11-longcang.png",
        ),
        (
            ROOT / "target-round11/C/runs/run-005/fonts/long-cang/crop-3x4.png",
            "baseline-r11-longcang-crop.png",
        ),
        (
            ROOT / "target-round11/C/runs/run-005/fonts/zhi-mang-xing/physics.png",
            "baseline-r11-zhimang.png",
        ),
        (
            ROOT / "target-round11/C/runs/run-005/fonts/zhi-mang-xing/crop-3x4.png",
            "baseline-r11-zhimang-crop.png",
        ),
    ]
    for source, name in copies:
        manifest.append(copy(source, name))

    crops = [
        (RUN / "outputs/inkzi/author.png", "crop-inkzi-author.png", (0, 0, 900, 228)),
        (
            RUN / "outputs/inkzi/unified_page_manual.png",
            "crop-inkzi-unified.png",
            (70, 90, 1070, 590),
        ),
        (
            RUN / "outputs/bimo/author_approx_continuous.png",
            "crop-bimo-author.png",
            (60, 60, 1060, 560),
        ),
        (
            RUN / "outputs/bimo/unified_main.png",
            "crop-bimo-unified.png",
            (60, 60, 1060, 560),
        ),
        (RUN / "outputs/pengpt/author.png", "crop-pengpt-author.png", (0, 0, 900, 280)),
        (
            RUN / "outputs/pengpt/unified_sheet_w30.png",
            "crop-pengpt-unified.png",
            (0, 0, 900, 310),
        ),
        (
            RUN / "outputs/pengpt/stress_t1.png",
            "crop-pengpt-stress.png",
            (0, 0, 900, 287),
        ),
    ]
    for source, name, box in crops:
        manifest.append(crop(source, name, box))

    (RUN / "report/assets-manifest.json").write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8"
    )
    print(f"assets={len(manifest)} dir={ASSETS}")


if __name__ == "__main__":
    main()
