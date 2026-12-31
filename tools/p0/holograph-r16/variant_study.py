#!/usr/bin/env python3
"""Round 16 E: read-only Holograph trajectory studies.

This module never edits upstream code or the source presets. It reads the
three approved presets from the R16 read-only source copy, measures real
variant trajectories, and can write derived preset data only below the R16
run copy for later comparison renders.

Run with the approved R14 venv interpreter and -B, for example:

  <R14>/venv/Scripts/python.exe -B tools/p0/holograph-r16/variant_study.py analyze
"""
from __future__ import annotations

import argparse
import copy
import json
import math
import pickle
import re
import shutil
import subprocess
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy import ndimage
from scipy.spatial import cKDTree

import holograph_r16 as hr

PRESETS = ["neatest", "neat_round", "neat"]
PRESET_DIRS = {p: f"preset_{p}" for p in PRESETS}
FOCUS = "衡速量移质"
CELL = 160
SPAN = 120.0
LINE_WIDTH = 5
SUPERSAMPLE = 2


def now():
    return hr.now()


def load_gen(preset: str) -> dict:
    p = hr.R16_SOURCE / "data" / "p3" / PRESET_DIRS[preset] / "gen.pkl"
    if not p.is_file():
        raise hr.Refusal(f"preset gen.pkl missing: {p}")
    with open(p, "rb") as f:
        return pickle.load(f)


def sample_sets() -> dict:
    s1 = (hr.INPUTS / "section1.md").read_text(encoding="utf-8")
    s2 = (hr.INPUTS / "section2.md").read_text(encoding="utf-8")
    full = (hr.INPUTS / "sample.md").read_text(encoding="utf-8")
    cjk = lambda t: [c for c in t if "\u3400" <= c <= "\u9fff"]
    a, b, f = cjk(s1), cjk(s2), cjk(full)
    return {
        "section1_unique": sorted(set(a)), "section2_unique": sorted(set(b)),
        "full_unique": sorted(set(f)), "section1_occurrences": len(a),
        "section2_occurrences": len(b), "full_occurrences": len(f),
        "only_section1": sorted(set(a) - set(b)), "only_section2": sorted(set(b) - set(a)),
        "shared": sorted(set(a) & set(b)),
        "counts": {c: a.count(c) for c in sorted(set(a))},
    }


def render_mask(strokes) -> tuple[np.ndarray, dict]:
    """Renderer-style max-side normalisation into a common 160 px cell."""
    pts = [np.asarray(s, dtype=np.float64) for s in strokes]
    allp = np.concatenate(pts, 0)
    lo, hi = allp.min(0), allp.max(0)
    w, h = hi[0] - lo[0], hi[1] - lo[1]
    ref = max(w, h, 1e-6)
    k = SPAN / ref
    S = SUPERSAMPLE
    im = Image.new("L", (CELL * S, CELL * S), 0)
    d = ImageDraw.Draw(im)
    c = (CELL * S / 2.0, CELL * S / 2.0)
    for s in pts:
        q = (s - (lo + hi) / 2.0) * k * S + np.array(c)
        xy = [(float(x), float(y)) for x, y in q]
        if len(xy) >= 2:
            d.line(xy, fill=255, width=LINE_WIDTH * S, joint="curve")
    im = im.resize((CELL, CELL), Image.Resampling.LANCZOS)
    arr = np.asarray(im) > 96
    return arr, {"w": float(w), "h": float(h), "ref": float(ref), "k": float(k),
                 "raw_bbox": [float(lo[0]), float(lo[1]), float(hi[0]), float(hi[1])]}


def endpoint_link_fraction(strokes, ref: float, tol_frac: float = 0.04) -> float:
    """Fraction of stroke endpoints touching another stroke within 4% of max bbox side.

    This is a geometric proxy for natural joins, not a semantic judge.
    """
    pts = [np.asarray(s, dtype=np.float64) for s in strokes]
    if len(pts) < 2:
        return 0.0
    trees = [cKDTree(p) for p in pts]
    tol = tol_frac * ref
    hit = 0
    total = 0
    for i, p in enumerate(pts):
        for endpoint in (p[0], p[-1]):
            total += 1
            best = math.inf
            for j, tree in enumerate(trees):
                if i == j:
                    continue
                dist, _ = tree.query(endpoint, k=1)
                best = min(best, float(dist))
            if best <= tol:
                hit += 1
    return hit / max(total, 1)


def analyze_char(strokes_list: list) -> dict:
    n = len(strokes_list)
    masks = []
    rows = []
    for strokes in strokes_list:
        mask, geom = render_mask(strokes)
        masks.append(mask)
        ys, xs = np.nonzero(mask)
        cx, cy = float(xs.mean()), float(ys.mean())
        centroid = [(cx - CELL / 2.0) / SPAN, (cy - CELL / 2.0) / SPAN]
        labeled, cc = ndimage.label(ndimage.binary_dilation(mask, iterations=1),
                                    structure=np.ones((3, 3), dtype=bool))
        rows.append({
            "stroke_count": len(strokes), "point_count": int(sum(len(s) for s in strokes)),
            "width": geom["w"], "height": geom["h"], "aspect": geom["w"] / max(geom["h"], 1e-6),
            "centroid": centroid, "ink_area": int(mask.sum()),
            "components_dilated_1px": int(cc),
            "endpoint_link_fraction": endpoint_link_fraction(strokes, geom["ref"]),
            "bbox": geom["raw_bbox"],
        })
    # pairwise bitmap IoU: a direct check that variants are not duplicates.
    ious = []
    for i in range(n):
        for j in range(i + 1, n):
            u = int(np.logical_or(masks[i], masks[j]).sum())
            ious.append(float(np.logical_and(masks[i], masks[j]).sum()) / max(u, 1))
    med_c = np.median(np.array([r["centroid"] for r in rows]), 0)
    med_a = float(np.median([r["aspect"] for r in rows]))
    for r in rows:
        r["centroid_dev_from_median"] = float(np.linalg.norm(np.array(r["centroid"]) - med_c))
        r["aspect_dev_from_median"] = abs(r["aspect"] - med_a)
    # Majority-ink coverage: a proxy for component completeness. Only meaningful
    # with at least three variants; with two variants there is no majority.
    recall = [1.0] * n
    consensus_px = 0
    if n >= 3:
        dil = [ndimage.binary_dilation(m, iterations=1) for m in masks]
        freq = np.sum(np.stack(dil), axis=0)
        need = int(math.ceil(0.6 * n))
        consensus = freq >= need
        consensus_px = int(consensus.sum())
        if consensus_px:
            recall = [float(np.logical_and(consensus, d).sum()) / consensus_px for d in dil]
        else:
            recall = [1.0] * n
    for r, val in zip(rows, recall):
        r["consensus_recall"] = float(val)
    return {
        "variant_count": n,
        "variants": rows,
        "pairwise_iou": {"median": float(np.median(ious)) if ious else None,
                         "min": float(min(ious)) if ious else None,
                         "max": float(max(ious)) if ious else None,
                         "all": ious},
        "identical_mask_pairs": sum(1 for v in ious if v >= 0.9999),
        "consensus_pixels": consensus_px,
        "stroke_count_mode": int(np.bincount([r["stroke_count"] for r in rows]).argmax()),
    }


def cmd_analyze(_args):
    gate = hr.check_gate()
    if not hr.PREPARED.is_file():
        raise hr.Refusal("run is not prepared")
    ss = sample_sets()
    needed = ss["full_unique"]
    out = {
        "generated_at": now(), "gate": gate, "presets": PRESETS,
        "sample": ss, "focus": FOCUS, "metrics": {},
        "renderer": {"scale": "k = SPAN / max(raw bbox width, height)", "cell_px": CELL,
                     "span_px": SPAN, "mask_line_px": LINE_WIDTH,
                     "consensus": "dilate mask 1px; require >=60% of variants; recall of majority ink"},
    }
    for preset in PRESETS:
        g = load_gen(preset)
        cjk = g.get("cjk", {})
        own = g.get("own_cjk", {})
        missing = [c for c in needed if not cjk.get(c)]
        char_data = {}
        for c in needed:
            if not cjk.get(c):
                continue
            char_data[c] = analyze_char(cjk[c])
        vals = [char_data[c]["variant_count"] for c in needed if c in char_data]
        hist = {}
        for v in vals:
            hist[str(v)] = hist.get(str(v), 0) + 1
        all_ious = [v for d in char_data.values() for v in (d["pairwise_iou"]["all"] or [])]
        rows = [r for c in char_data.values() for r in c["variants"]]
        out["metrics"][preset] = {
            "char_data": char_data,
            "summary": {
                "total_cjk_in_gen": len(cjk), "own_cjk_count": len(own),
                "sample_unique": len(needed), "missing_from_gen": missing,
                "variant_count_hist": dict(sorted(hist.items(), key=lambda kv: int(kv[0]))),
                "min_variants": min(vals), "max_variants": max(vals),
                "mean_variants": sum(vals) / len(vals),
                "chars_ge3": sum(1 for v in vals if v >= 3),
                "pairwise_iou_median_over_all_pairs": float(np.median(all_ious)) if all_ious else None,
                "identical_mask_pairs": sum(c["identical_mask_pairs"] for c in char_data.values()),
                "chars_with_low_consensus_var": [
                    c for c, d in char_data.items()
                    if d["variant_count"] >= 3 and min(v["consensus_recall"] for v in d["variants"]) < 0.85
                ],
                "chars_with_low_link_var": [
                    c for c, d in char_data.items()
                    if d["variant_count"] >= 3 and
                    max(v["endpoint_link_fraction"] for v in d["variants"]) -
                    min(v["endpoint_link_fraction"] for v in d["variants"]) > 0.25
                ],
                "mean_centroid_dev": float(np.mean([r["centroid_dev_from_median"] for r in rows])),
                "p90_centroid_dev": float(np.percentile([r["centroid_dev_from_median"] for r in rows], 90)),
            },
        }
    out["focus_metrics"] = {
        p: {c: out["metrics"][p]["char_data"][c] for c in FOCUS if c in out["metrics"][p]["char_data"]}
        for p in PRESETS
    }
    hr.ensure_dir(hr.RUN / "results", hr.RUN, "results")
    hr.write_json(hr.RUN / "results" / "trajectory-metrics.json", out)
    print(json.dumps({p: out["metrics"][p]["summary"] for p in PRESETS}, ensure_ascii=False, indent=2))
    return 0


def variant_rows(c: dict) -> list[dict]:
    n = c["variant_count"]
    all_iou = c["pairwise_iou"]["all"] or []
    pairs = []
    k = 0
    for i in range(n):
        for j in range(i + 1, n):
            pairs.append((i, j, float(all_iou[k])))
            k += 1
    rows = []
    for i, v in enumerate(c["variants"]):
        r = dict(v)
        r["i"] = i
        r["mean_iou"] = sum(x for a, b, x in pairs if a == i or b == i) / max(n - 1, 1)
        rows.append(r)
    return rows


def rank_score(rows: list[dict], keys: list[tuple[str, bool]]) -> list[int]:
    """keys: [(field, higher_is_better)]; smaller total rank is better."""
    n = len(rows)
    score = [0] * n
    for key, higher in keys:
        order = sorted(range(n), key=lambda i: rows[i][key], reverse=higher)
        for pos, idx in enumerate(order):
            score[idx] += pos
    return score


def choose_indices(rows: list[dict], rule: str) -> list[int]:
    n = len(rows)
    if n <= 2:
        return list(range(n))
    if rule == "C2":
        score = rank_score(rows, [("mean_iou", True), ("centroid_dev_from_median", False),
                                  ("aspect_dev_from_median", False), ("endpoint_link_fraction", True)])
        order = sorted(range(n), key=lambda i: (score[i], -rows[i]["mean_iou"],
                                                rows[i]["centroid_dev_from_median"], i))
        return sorted(order[:2])
    if rule == "F2":
        med = float(np.median([r["endpoint_link_fraction"] for r in rows]))
        pool = [i for i in range(n) if rows[i]["endpoint_link_fraction"] >= med]
        if len(pool) < 2:
            pool = list(range(n))
        order = sorted(pool, key=lambda i: (-rows[i]["mean_iou"], rows[i]["centroid_dev_from_median"],
                                            -rows[i]["endpoint_link_fraction"], i))
        return sorted(order[:2])
    raise hr.Refusal(f"unknown selection rule: {rule}")


def balanced_pool(variants: list, chosen: list[int]) -> list:
    """Keep chosen variants in their original slots; fill other slots with chosen
    real variants only, balancing how often each appears. Pool length is kept so
    the upstream RNG call ranges do not change. No new trajectory is created."""
    n = len(variants)
    if n <= 2:
        return list(variants)
    chosen = sorted(chosen)
    out = list(variants)
    counts = {i: 1 for i in chosen}
    for k in range(n):
        if k in counts:
            continue
        pick = min(chosen, key=lambda i: (counts[i], i))
        out[k] = variants[pick]
        counts[pick] += 1
    return out


def selected_metrics(rows: list[dict], chosen: list[int]) -> dict:
    sel = [rows[i] for i in chosen]
    return {
        "n_selected": len(sel),
        "mean_iou": float(np.mean([r["mean_iou"] for r in sel])),
        "centroid_dev": float(np.mean([r["centroid_dev_from_median"] for r in sel])),
        "aspect_dev": float(np.mean([r["aspect_dev_from_median"] for r in sel])),
        "link_fraction": float(np.mean([r["endpoint_link_fraction"] for r in sel])),
    }


def all_metrics(rows: list[dict]) -> dict:
    return {
        "n_selected": len(rows),
        "mean_iou": float(np.mean([r["mean_iou"] for r in rows])),
        "centroid_dev": float(np.mean([r["centroid_dev_from_median"] for r in rows])),
        "aspect_dev": float(np.mean([r["aspect_dev_from_median"] for r in rows])),
        "link_fraction": float(np.mean([r["endpoint_link_fraction"] for r in rows])),
    }


def projection_for(cd: dict, ss: dict, rule: str) -> dict:
    sets = {
        "section1_unique": ss["section1_unique"], "section2_unique": ss["section2_unique"],
        "only_section1": ss["only_section1"], "only_section2": ss["only_section2"],
        "full_unique": ss["full_unique"],
    }
    out = {"rule": rule}
    for k, chars in sets.items():
        chars = [c for c in chars if c in cd]
        rows_all, rows_sel, changed = [], [], 0
        for c in chars:
            rr = variant_rows(cd[c])
            idx = choose_indices(rr, rule)
            rows_all += rr
            rows_sel += [rr[i] for i in idx]
            if set(idx) != set(range(len(rr))):
                changed += 1
        out[k] = {"chars": len(chars), "changed_chars": changed,
                  "all": all_metrics(rows_all), "selected": all_metrics(rows_sel)}
    return out


def cmd_select(args):
    gate = hr.check_gate()
    if not hr.PREPARED.is_file():
        raise hr.Refusal("not prepared")
    metrics_path = hr.RUN / "results" / "trajectory-metrics.json"
    metrics = json.loads(metrics_path.read_text(encoding="utf-8"))
    ss = metrics["sample"]
    rules = args.rules
    for rule in rules:
        if rule not in ("C2", "F2"):
            raise hr.Refusal(f"unknown rule: {rule}")
    # Projection evidence for all three baselines; rule selection was made on section1.
    projection = {}
    for p in PRESETS:
        projection[p] = {rule: projection_for(metrics["metrics"][p]["char_data"], ss, rule)
                         for rule in rules}
    hr.write_json(hr.RUN / "results" / "selection-projection.json",
                  {"generated_at": now(), "gate": gate, "rules": rules,
                   "note": "Metric projection only; full-page renders are produced for the chosen base only.",
                   "by_preset": projection})
    # Build derived preset directories only inside the R16 source copy.
    base = args.base
    if base not in PRESETS:
        raise hr.Refusal(f"base preset not in the three approved presets: {base}")
    base_dir = hr.R16_SOURCE / "data" / "p3" / PRESET_DIRS[base]
    g = load_gen(base)
    sd = ss["full_unique"]
    manifests = {}
    for rule in rules:
        name = f"{base}_r16{rule.lower()}"
        new_dir = hr.R16_SOURCE / "data" / "p3" / f"preset_{name}"
        if new_dir.exists():
            raise hr.Refusal(f"derived preset already exists (refusing overwrite): {new_dir}")
        g2 = copy.deepcopy(g)
        changes = {}
        for ch in sd:
            c = metrics["metrics"][base]["char_data"][ch]
            rr = variant_rows(c)
            chosen = choose_indices(rr, rule)
            orig = g2["cjk"][ch]
            if len(orig) > 2:
                g2["cjk"][ch] = balanced_pool(orig, chosen)
                changes[ch] = {
                    "original_count": len(orig), "selected_indices": chosen,
                    "stroke_counts": [rr[i]["stroke_count"] for i in chosen],
                    "balanced_slots": len(g2["cjk"][ch]),
                    "chosen_slot_count": {str(i): sum(1 for x in g2["cjk"][ch] if x is orig[i])
                                          for i in chosen},
                }
            else:
                changes[ch] = {"original_count": len(orig), "selected_indices": chosen,
                               "unchanged": True}
        new_dir.mkdir(parents=True, exist_ok=False)
        for p in base_dir.iterdir():
            if p.is_file() and p.name != "gen.pkl":
                shutil.copy2(p, new_dir / p.name)
        with open(new_dir / "gen.pkl", "wb") as f:
            pickle.dump(g2, f, protocol=4)
        manifest = {
            "generated_at": now(), "gate": gate, "base_preset": base, "derived_preset": name,
            "mode": "preset", "rule": rule, "seed_note": "render seed is fixed separately: 20261231",
            "input": "sample.md", "input_sha256": hr.sha256(hr.INPUTS / "sample.md"),
            "full_unique": len(sd), "section1_unique": len(ss["section1_unique"]),
            "section2_unique": len(ss["section2_unique"]),
            "section2_unseen_unique": len(ss["only_section2"]),
            "changed_chars": sum(1 for v in changes.values() if not v.get("unchanged")),
            "slot_length_preserved": all(len(g2["cjk"][c]) == len(g["cjk"][c]) for c in sd),
            "all_slots_are_real_selected_variants": True,
            "changes": changes,
            "derived_gen_bytes": (new_dir / "gen.pkl").stat().st_size,
            "projection": projection[base][rule],
        }
        manifest_path = hr.RUN / "results" / f"selection-{base}-{rule}.json"
        hr.write_json(manifest_path, manifest)
        manifests[name] = manifest
        print(json.dumps({"derived_preset": name, "changed_chars": manifest["changed_chars"],
                          "section2_unseen": manifest["section2_unseen_unique"],
                          "projection_section2": projection[base][rule]["section2_unique"]},
                         ensure_ascii=False))
    hr.write_json(hr.RUN / "results" / "selection-manifests.json",
                  {"generated_at": now(), "base": base, "rules": rules, "derived": manifests})
    return 0


def cmd_probe(args):
    gate = hr.check_gate()
    if not hr.PREPARED.is_file():
        raise hr.Refusal("not prepared")
    if not re.fullmatch(r"[A-Za-z0-9._-]+", args.label):
        raise hr.Refusal("probe label has invalid characters")
    src_input = hr.require_under(hr.INPUTS / args.input, hr.INPUTS, "probe input")
    if not src_input.is_file():
        raise hr.Refusal(f"probe input is missing: {src_input}")
    outdir = hr.ensure_dir(hr.RUN / "outputs" / "probes" / args.label, hr.RUN, "probe output")
    prefix = outdir / args.label
    logpath = hr.RUN / "logs" / f"probe-{args.label}.json"
    env = hr.build_env()
    env["R16_PROBE_LOG"] = str(logpath)
    cmd = [str(hr.R14_PY), "-B", str(Path(__file__).with_name("render_probe.py")),
           "--name", f"preset_{args.preset}", "--md", str(src_input), "--paper", "ruled_cream",
           "--look", "pdf", "--out", str(prefix), "--seed", str(args.seed)]
    proc = subprocess.run(cmd, cwd=str(hr.R16_SOURCE), env=env, capture_output=True, text=True,
                          encoding="utf-8", errors="replace", timeout=600)
    meta = {
        "generated_at": now(), "gate": gate, "label": args.label, "preset": args.preset,
        "input": args.input, "input_sha256": hr.sha256(src_input), "seed": args.seed,
        "exit_code": proc.returncode, "stdout": proc.stdout[-4000:], "stderr": proc.stderr[-4000:],
        "probe_log": str(logpath), "output_prefix": str(prefix),
    }
    hr.write_json(hr.RUN / "logs" / f"probe-{args.label}.meta.json", meta)
    if proc.returncode != 0:
        raise hr.Refusal(f"probe render failed, exit {proc.returncode}; see {logpath.with_suffix('.meta.json')}")
    entries = json.loads(logpath.read_text(encoding="utf-8"))["entries"]
    print(json.dumps({"label": args.label, "preset": args.preset, "seed": args.seed,
                      "cjk_occurrences": len(entries),
                      "first_entries": entries[:5]}, ensure_ascii=False))
    return 0


def cmd_sheets(_args):
    gate = hr.check_gate()
    if not hr.PREPARED.is_file():
        raise hr.Refusal("run is not prepared")
    outdir = hr.ensure_dir(hr.RUN / "analysis" / "variant-sheets", hr.RUN, "variant sheets")
    fandol = hr.R16_TEXHOME / "fonts" / "opentype" / "public" / "fandol" / "FandolSong-Regular.otf"
    dejavu = hr.REPO / "target-round12" / "E" / "venv" / "Lib" / "site-packages" / "matplotlib" / "mpl-data" / "fonts" / "ttf" / "DejaVuSans.ttf"
    if not fandol.is_file() or not dejavu.is_file():
        raise hr.Refusal("variant sheet fonts are missing")
    manifest = []
    for preset in PRESETS:
        g = load_gen(preset)
        cjk = g["cjk"]
        maxv = max(len(cjk[c]) for c in FOCUS)
        cell, labelh, gap, leftw, top, cols = 200, 34, 14, 80, 84, maxv
        W = leftw + cols * (cell + gap) + gap
        H = top + len(FOCUS) * (cell + labelh + gap) + gap
        canvas = Image.new("RGB", (W, H), (247, 244, 236))
        d = ImageDraw.Draw(canvas)
        f_title = ImageFont.truetype(str(dejavu), 22)
        f_lab = ImageFont.truetype(str(dejavu), 14)
        f_cn = ImageFont.truetype(str(fandol), 30)
        f_small = ImageFont.truetype(str(dejavu), 13)
        d.text((20, 14), f"{preset} / focus-character variants (raw trajectories, max-side scaled)",
               font=f_title, fill=(25, 50, 50))
        d.text((20, 40), "column = variant index; label = stroke count; 200 px cells; ink max side 160 px; no semantic editing.",
               font=f_lab, fill=(85, 95, 95))
        for ri, ch in enumerate(FOCUS):
            y0 = top + ri * (cell + labelh + gap)
            d.text((18, y0 + cell // 2 - 18), ch, font=f_cn, fill=(20, 60, 56))
            for ci, v in enumerate(cjk[ch]):
                x0 = leftw + ci * (cell + gap)
                d.rectangle([x0, y0, x0 + cell - 1, y0 + cell - 1], fill=(255, 253, 246), outline=(210, 202, 184))
                P = np.concatenate([np.asarray(s, float) for s in v], 0)
                lo, hi = P.min(0), P.max(0)
                k = 160.0 / max(float((hi - lo)[0]), float((hi - lo)[1]), 1e-6)
                for s in v:
                    q = (np.asarray(s, float) - (lo + hi) / 2.0) * k
                    xy = [(float(x0 + cell / 2 + a), float(y0 + cell / 2 + b)) for a, b in q]
                    if len(xy) >= 2:
                        d.line(xy, fill=(22, 24, 26), width=3, joint="curve")
                d.text((x0 + 6, y0 + cell + 7), f"#{ci}  {len(v)} strokes", font=f_small, fill=(60, 70, 70))
        dst = outdir / f"{PRESET_DIRS[preset]}.png"
        canvas.save(dst)
        manifest.append({"preset": preset, "path": str(dst), "width": W, "height": H,
                         "focus": FOCUS, "counts": {c: len(cjk[c]) for c in FOCUS}})
    hr.write_json(hr.RUN / "results" / "variant-sheets.json",
                  {"generated_at": now(), "gate": gate, "sheets": manifest})
    print(json.dumps(manifest, ensure_ascii=False, indent=2))
    return 0


def make_parser():
    ap = argparse.ArgumentParser(description="Round 16 E Holograph trajectory study")
    sub = ap.add_subparsers(dest="command", required=True)
    sub.add_parser("analyze", help="measure real variant trajectories and write metrics").set_defaults(func=cmd_analyze)
    sub.add_parser("sheets", help="render focus-character variant contact sheets").set_defaults(func=cmd_sheets)
    p = sub.add_parser("select", help="build derived presets from selected real variants (same base preset)")
    p.add_argument("--base", default="neatest", choices=PRESETS)
    p.add_argument("--rules", nargs="+", default=["C2", "F2"], choices=["C2", "F2"])
    p.set_defaults(func=cmd_select)
    p = sub.add_parser("probe", help="render a small/real input through runtime variant logging")
    p.add_argument("--preset", required=True)
    p.add_argument("--input", required=True)
    p.add_argument("--label", required=True)
    p.add_argument("--seed", type=int, default=20261231)
    p.set_defaults(func=cmd_probe)
    return ap


def main():
    args = make_parser().parse_args()
    try:
        return args.func(args)
    except hr.Refusal as exc:
        print(f"REFUSED: {exc}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
