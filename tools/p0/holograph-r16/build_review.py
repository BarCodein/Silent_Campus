#!/usr/bin/env python3
"""Build the R16 blind-review page and the separate answer key.

The blind page and its assets contain neutral labels A-E only. The mapping to
presets, selection rules and render metadata is written separately to key.json.
"""
from __future__ import annotations

import argparse
import json
import random
import shutil
import sys
from pathlib import Path

from PIL import Image

import holograph_r16 as hr

TOOL = hr.TOOL
REPORT = hr.RUN / "report"
ASSETS = REPORT / "assets" / "samples"
SAMPLE_IDS = ["base-neatest", "base-neat_round", "base-neat", "c2-neatest", "f2-neatest"]
DISPLAY = {"neatest": "最工整", "neat_round": "工整圆润", "neat": "工整"}
SAMPLE_INFO = {
    "base-neatest": {"role": "native_baseline", "preset": "neatest", "rule": None,
                     "logs": ["base-neatest-s1", "base-neatest-s2"], "derived": None},
    "base-neat_round": {"role": "native_baseline", "preset": "neat_round", "rule": None,
                        "logs": ["base-neat_round-s1", "base-neat_round-s2"], "derived": None},
    "base-neat": {"role": "native_baseline", "preset": "neat", "rule": None,
                  "logs": ["base-neat-s1", "base-neat-s2"], "derived": None},
    "c2-neatest": {"role": "derived_selection", "preset": "neatest", "rule": "C2",
                   "logs": ["c2-neatest-s1", "c2-neatest-s2"], "derived": "neatest_r16c2"},
    "f2-neatest": {"role": "derived_selection", "preset": "neatest", "rule": "F2",
                   "logs": ["f2-neatest-s1", "f2-neatest-s2"], "derived": "neatest_r16f2"},
}
VIEWS = {
    "page1": {"file": "page1.png", "name": "整页 1", "box": None},
    "page2": {"file": "page2.png", "name": "整页 2", "box": None},
    "top": {"file": "top.png", "name": "局部·上", "box": (55, 60, 760, 300)},
    "mid": {"file": "mid.png", "name": "局部·中", "box": (55, 300, 760, 663)},
    "tail": {"file": "tail.png", "name": "局部·下", "box": (55, 663, 760, 860)},
}


def label_map():
    order = SAMPLE_IDS[:]
    random.Random(1616).shuffle(order)
    return {chr(65 + i): sid for i, sid in enumerate(order)}


def copy_pages(sid: str, label: str):
    src = hr.RUN / "outputs" / "comparison" / sid
    dst = hr.ensure_dir(ASSETS / label, hr.RUN, f"blind assets {label}")
    out = {}
    for view in ("page1", "page2"):
        s = src / f"{view}.png"
        if not s.is_file():
            raise hr.Refusal(f"comparison page missing: {s}")
        if Image.open(s).size != (1536, 2048):
            raise hr.Refusal(f"comparison page is not 1536x2048: {s}")
        shutil.copy2(s, dst / f"{view}.png")
        out[view] = {"path": f"assets/samples/{label}/{view}.png",
                     "bytes": (dst / f"{view}.png").stat().st_size, "sha256": hr.sha256(dst / f"{view}.png")}
    with Image.open(src / "page2.png") as im:
        for view in ("top", "mid", "tail"):
            box = VIEWS[view]["box"]
            cropped = im.crop(box).convert("RGB")
            p = dst / f"{view}.png"
            cropped.save(p)
            out[view] = {"path": f"assets/samples/{label}/{view}.png", "box": list(box),
                         "width": cropped.width, "height": cropped.height,
                         "bytes": p.stat().st_size, "sha256": hr.sha256(p)}
    return out


def overview_html(labels):
    parts = ['<div class="sample-grid">']
    for label in labels:
        parts.append('<article class="sample">')
        parts.append(f'<h3><span class="dot">{label}</span>样本 {label}</h3>')
        for view in ("page1", "page2"):
            v = "第一页" if view == "page1" else "第二页"
            parts.append(
                f'<figure class="pagefig"><img class="zoomable" src="assets/samples/{label}/{view}.png" '
                f'width="1536" height="2048" loading="lazy" alt="匿名样本 {label} {v}整页" '
                f'data-zoom="assets/samples/{label}/{view}.png">'
                f'<figcaption>{v} · <a class="open" href="assets/samples/{label}/{view}.png" target="_blank" rel="noopener">原尺寸</a></figcaption></figure>')
        parts.append('</article>')
    parts.append('</div>')
    return "\n".join(parts)


def detail_html(labels):
    parts = []
    for view in ("top", "mid", "tail"):
        v = VIEWS[view]
        parts.append(f'<div class="detail-row"><h4>{v["name"]} · '
                     f'{"小节标题、首行与嵌套分式" if view=="top" else "速度/积分、矩阵与相邻行" if view=="mid" else "稿末：末行与分段函数"}</h4>')
        parts.append('<div class="detail-grid">')
        for label in labels:
            parts.append(
                f'<figure><img class="zoomable" src="assets/samples/{label}/{view}.png" '
                f'width="{705 if view!="page2" else 1536}" height="{240 if view=="top" else 363 if view=="mid" else 197 if view=="tail" else 2048}" '
                f'loading="lazy" alt="匿名样本 {label} 局部 {view}">'
                f'<figcaption><strong>{label}</strong> · 局部{ "上" if view=="top" else "中" if view=="mid" else "下" }</figcaption></figure>')
        parts.append('</div></div>')
    return "\n".join(parts)


def render_status(names):
    results = []
    for name in names:
        p = hr.RUN / "logs" / "renders" / f"{name}.json"
        if not p.is_file():
            raise hr.Refusal(f"render metadata missing: {p}")
        meta = json.loads(p.read_text(encoding="utf-8"))
        an = meta["analysis"]
        results.append({
            "name": name, "exit_code": meta["exit_code"], "pages": an.get("pages_reported"),
            "missing_chinese": an.get("chinese_not_in_any_library", []),
            "borrowed": an.get("chinese_borrowed", []), "cannot_write": an.get("cannot_write", []),
            "missing_handwriting": an.get("missing_handwriting", []),
            "tex_errors": an.get("tex_errors"), "mathtext_fallback": an.get("mathtext_fallback"),
            "wall_seconds": meta.get("wall_seconds"), "log": f"logs/renders/{name}.log",
        })
    return results


def build(force=False):
    gate = hr.check_gate()
    if not hr.PREPARED.is_file():
        raise hr.Refusal("run is not prepared")
    template_path = TOOL / "review_template.html"
    if not template_path.is_file():
        raise hr.Refusal("review template is missing")
    if REPORT.exists():
        if not force:
            raise hr.Refusal("report directory already exists; use --force to rebuild")
        shutil.rmtree(REPORT)
    hr.ensure_dir(REPORT, hr.RUN, "report root")
    labels = label_map()
    labels_sorted = sorted(labels)
    # Copy neutral page assets and generate the same crop windows for every label.
    assets = {}
    for lab in labels_sorted:
        assets[lab] = copy_pages(labels[lab], lab)
    template = template_path.read_text(encoding="utf-8")
    html = template.replace("<!--OVERVIEW-->", overview_html(labels_sorted))
    html = html.replace("<!--DETAIL_ROWS-->", detail_html(labels_sorted))
    (REPORT / "index.html").write_text(html, encoding="utf-8")
    # Separate answer key. Nothing here is in index.html or its scripts.
    input_sha = hr.sha256(hr.INPUTS / "sample.md")
    key = {
        "generated_at": hr.now(), "gate": gate, "warning": "查看盲评页并记录偏好后再读此答案表",
        "blind_label_method": "random.Random(1616).shuffle(SAMPLE_IDS); mapping is not present in index.html",
        "labels": {},
        "common": {
            "input": "docs/agents/round16/sample.md", "input_sha256": input_sha,
            "seed": 20261231, "paper": "ruled_cream", "look": "ipad/pdf native; 3:4 pages normalized",
            "page_size_png": [1536, 2048], "page_size_pdf_pt": [576, 768],
            "section1_pages": 1, "section2_pages": 1, "total_pages": 2,
            "crop_boxes_page2": {v: VIEWS[v]["box"] for v in ("top", "mid", "tail")},
            "input_characters": "10 lines, 110 CJK occurrences, 79 unique, 9 display formulas",
            "section1_unique_cjk": 40, "section2_unique_cjk": 51, "section2_unseen_cjk": 39,
        },
    }
    for lab in labels_sorted:
        sid = labels[lab]
        info = SAMPLE_INFO[sid]
        status = render_status(info["logs"])
        entry = {
            "sample_id": sid, "label": lab,
            "role": "native_baseline" if info["role"] == "native_baseline" else "derived_selection",
            "preset": info["preset"], "preset_display_name_zh": DISPLAY[info["preset"]],
            "rule": info["rule"], "derived_preset": info["derived"],
            "seed": 20261231, "input_sha256": input_sha,
            "pages": 2, "png_size": [1536, 2048],
            "blind_page_assets": {k: v["path"] for k, v in assets[lab].items()},
            "crop_boxes": {v: VIEWS[v]["box"] for v in ("top", "mid", "tail")},
            "render": status,
            "missing_chars": 0 if all(not x["missing_chinese"] and not x["borrowed"] and not x["cannot_write"] for x in status) else "see render",
            "missing_symbols": 0 if all(not x["missing_handwriting"] for x in status) else "see render",
            "formula_fallbacks": sum((x["mathtext_fallback"] or 0) for x in status),
            "tex_errors": sum((x["tex_errors"] or 0) for x in status),
        }
        if info["rule"]:
            manifest_path = hr.RUN / "results" / f"selection-{info['preset']}-{info['rule']}.json"
            man = json.loads(manifest_path.read_text(encoding="utf-8"))
            entry["change"] = {
                "kind": "same-preset real trajectory selection; no new strokes, no cross-preset borrowing",
                "rule": info["rule"],
                "changed_sample_characters": man["changed_chars"],
                "slot_length_preserved": man["slot_length_preserved"],
                "variant_pool": "original length, filled only with the selected real variants",
                "selection_manifest": str(manifest_path.relative_to(hr.RUN)).replace("\\", "/"),
                "projection_second_section": man["projection"]["section2_unique"],
                "section2_unseen_unique": man["section2_unseen_unique"],
            }
            entry["rule_description"] = (
                "C2: 每字在形状中心度、重心稳定性、长宽稳定性、端点邻接四项的秩次和，取前 2 个真实变体"
                if info["rule"] == "C2" else
                "F2: 每字先要求端点邻接不低于字内中位，再按形状中心度取前 2 个真实变体"
            )
        else:
            entry["change"] = {"kind": "none", "note": "Holograph 原生预设"}
        key["labels"][lab] = entry
    (REPORT / "key.json").write_text(json.dumps(key, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    # Internal asset manifest for reproducibility, not linked from the blind page.
    review_manifest = {
        "generated_at": hr.now(), "gate": gate, "labels": labels,
        "assets": assets, "html_bytes": (REPORT / "index.html").stat().st_size,
        "key_bytes": (REPORT / "key.json").stat().st_size,
        "html_sha256": hr.sha256(REPORT / "index.html"),
        "key_sha256": hr.sha256(REPORT / "key.json"),
    }
    hr.write_json(hr.RUN / "results" / "review-manifest.json", review_manifest)
    print(json.dumps({"report": str(REPORT), "labels": labels, "html_bytes": review_manifest["html_bytes"]},
                     ensure_ascii=False, indent=2))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--force", action="store_true")
    args = ap.parse_args()
    try:
        build(force=args.force)
    except hr.Refusal as exc:
        print(f"REFUSED: {exc}", file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
