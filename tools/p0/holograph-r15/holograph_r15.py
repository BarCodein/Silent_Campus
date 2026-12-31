#!/usr/bin/env python3
"""Round 15 E: isolated Holograph preset screening.

Only this line's new run directory is written. The R14 environment is used
read-only as a source of the approved Holograph preset data, a copied TeX
tree, and the already-installed Python packages. No download or install path
exists in this script.

Run with the R14 venv interpreter and -B, for example:

    <R14>/venv/Scripts/python.exe -B tools/p0/holograph-r15/holograph_r15.py prepare

All path checks happen before the corresponding file operation. The TeX and
Python children get a minimal constructed environment; writable locations
(HOME, USERPROFILE, APPDATA, LOCALAPPDATA, TEMP, TMP, XDG, MPL, TeX caches,
HOLOGRAPH_HOME, Python caches and user base) point into target-round15/E/run-001.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import time
import traceback
from datetime import datetime, timedelta, timezone
from pathlib import Path

TZ = timezone(timedelta(hours=8))
SCRIPT = Path(__file__).resolve()
REPO = SCRIPT.parents[3]
TOOL = REPO / "tools" / "p0" / "holograph-r15"
INPUTS = TOOL / "inputs"
RUN_ID = "run-001"
RUN = REPO / "target-round15" / "E" / RUN_ID
R14 = REPO / "target-round14" / "E" / "run-001"
R14_SOURCE = R14 / "source" / "holograph"
R14_TEX = R14 / "tex"
R14_VENV = R14 / "venv"
R14_PY = R14_VENV / "Scripts" / "python.exe"
R14_PANDOC = R14_VENV / "Lib" / "site-packages" / "pypandoc" / "files" / "pandoc.exe"
README = REPO / "docs" / "agents" / "round15" / "README.md"
PREPARED = RUN / "prepared.json"
ISOLATION = RUN / "isolation.json"

R15_SOURCE = RUN / "source" / "holograph"
R15_TEX = RUN / "tex"
R15_TEXBIN = R15_TEX / "TinyTeX" / "bin" / "windows"
R15_TEXHOME = R15_TEX / "texhome"
TARGET_PDF_W = 576.0
TARGET_PDF_H = 768.0
TARGET_DPI = 192
TARGET_PNG = (1536, 2048)
SCREEN_ORDER = ["neatest", "neat", "neat_round", "neat_slim", "neat_slant",
                "neat_square", "upright", "round", "slanted", "cursive",
                "hurried", "tall", "wide", "big", "small"]

WRITABLE_ENV_KEYS = (
    "HOME", "USERPROFILE", "APPDATA", "LOCALAPPDATA", "TEMP", "TMP", "TMPDIR",
    "MPLCONFIGDIR", "XDG_CACHE_HOME", "XDG_CONFIG_HOME", "XDG_DATA_HOME",
    "PYTHONPYCACHEPREFIX", "PYTHONUSERBASE", "HOLOGRAPH_HOME",
    "FN_TEXBIN", "TEXMFHOME", "TEXMFCONFIG", "TEXMFVAR", "TEXMFCACHE",
)


class Refusal(RuntimeError):
    """A checked operation was refused before it could write."""


def now() -> str:
    return datetime.now(TZ).isoformat(timespec="seconds")


def sha256(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1024 * 1024), b""):
            h.update(block)
    return h.hexdigest().upper()


def is_reparse(path: Path) -> bool:
    try:
        st = os.lstat(path)
    except FileNotFoundError:
        return False
    attrs = getattr(st, "st_file_attributes", 0)
    flag = getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 0)
    return bool(attrs & flag) or stat.S_ISLNK(st.st_mode)


def no_reparse_chain(path: Path) -> None:
    p = Path(os.path.abspath(path))
    for q in [p, *p.parents]:
        if q.exists() and is_reparse(q):
            raise Refusal(f"reparse point on path chain, refusing: {q}")


def real(path: Path) -> str:
    return os.path.normcase(os.path.realpath(os.path.abspath(path)))


def under(path: Path, root: Path) -> bool:
    p = real(path)
    r = real(root)
    if p == r:
        return True
    try:
        return os.path.commonpath([p, r]) == r
    except ValueError:
        return False


def require_under(path: Path, root: Path | Path, label: str, strict: bool = False) -> Path:
    p = Path(os.path.abspath(path))
    no_reparse_chain(p)
    if not under(p, root) or (strict and real(p) == real(root)):
        raise Refusal(f"{label} is outside the allowed root, refusing: {p}")
    return p


def ensure_dir(path: Path, root: Path, label: str) -> Path:
    p = require_under(path, root, label)
    if not p.exists():
        if is_reparse(p.parent):
            raise Refusal(f"refusing to create under a reparse point: {label}")
        p.mkdir(parents=True, exist_ok=True)
    if not p.is_dir() or is_reparse(p):
        raise Refusal(f"{label} is not a normal directory: {p}")
    return p


def first_reparse(root: Path) -> str | None:
    if is_reparse(root):
        return str(root)
    for dirpath, dirnames, filenames in os.walk(root, followlinks=False):
        base = Path(dirpath)
        for name in dirnames + filenames:
            p = base / name
            if is_reparse(p):
                return str(p)
    return None


def inspect_tree(root: Path) -> dict:
    if not root.exists():
        raise Refusal(f"required tree is missing: {root}")
    if is_reparse(root):
        raise Refusal(f"tree root is a reparse point: {root}")
    files = 0
    dirs = 0
    total = 0
    newest = 0.0
    links: list[str] = []
    for dirpath, dirnames, filenames in os.walk(root, followlinks=False):
        dirs += 1
        base = Path(dirpath)
        for name in dirnames + filenames:
            p = base / name
            if is_reparse(p):
                links.append(str(p))
                continue
            st = os.lstat(p)
            if stat.S_ISREG(st.st_mode):
                files += 1
                total += st.st_size
                newest = max(newest, st.st_mtime)
    if links:
        raise Refusal(f"reparse point inside tree, refusing to copy from it: {links[0]}")
    return {"root": str(root), "files": files, "dirs": dirs, "bytes": total,
            "newest_mtime": datetime.fromtimestamp(newest, TZ).isoformat(timespec="seconds") if newest else None}


def check_gate() -> dict:
    if not README.is_file():
        raise Refusal("round 15 README is missing")
    text = README.read_text(encoding="utf-8")
    state = re.search(r"^STATE=(\S+)\s*$", text, re.M)
    base = re.search(r"^BASE=([0-9a-fA-F]+)\s*$", text, re.M)
    if not state or not base:
        raise Refusal("STATE or BASE line is missing")
    if state.group(1) != "RUNNING":
        raise Refusal(f"STATE is {state.group(1)}, not RUNNING")
    r = subprocess.run(["git", "rev-parse", "HEAD"], cwd=str(REPO), capture_output=True,
                       text=True, encoding="utf-8", errors="replace")
    if r.returncode != 0:
        raise Refusal("git rev-parse HEAD failed")
    head = r.stdout.strip()
    if head.lower() != base.group(1).lower():
        raise Refusal(f"HEAD {head} differs from BASE {base.group(1)}")
    return {"state": state.group(1), "base": base.group(1), "head": head}


def write_json(path: Path, obj: dict) -> None:
    p = require_under(path, RUN / "logs" if path.parent == RUN / "logs" else RUN, "JSON output")
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(json.dumps(obj, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def input_sha(name: str) -> str:
    p = require_under(INPUTS / name, INPUTS, "input")
    if not p.is_file():
        raise Refusal(f"input is missing: {p}")
    return sha256(p)


def inspect_inputs() -> dict:
    out = {}
    for p in sorted(INPUTS.glob("*.md")):
        if is_reparse(p):
            raise Refusal(f"input path is a reparse point: {p}")
        text = p.read_text(encoding="utf-8")
        out[p.name] = {"bytes": p.stat().st_size, "sha256": sha256(p),
                       "cjk_unique": len({c for c in text if "\u3400" <= c <= "\u9fff"}),
                       "lines": len(text.splitlines())}
    return out


def cmd_prepare(_args: argparse.Namespace) -> int:
    gate = check_gate()
    if RUN.exists():
        raise Refusal("target-round15/E/run-001 already exists; a fresh run id is required")
    for p in (REPO, R14, R14_SOURCE, R14_VENV, R14_TEX, R14_TEX / "TinyTeX",
              R14_TEX / "texhome", R14_TEX / "texmf-config", R14_TEX / "texmf-var",
              R14_TEX / "texmf-cache", R14_PY, R14_PANDOC):
        if not p.exists():
            raise Refusal(f"required read-only source is missing: {p}")
    no_reparse_chain(RUN)
    no_reparse_chain(REPO)
    no_reparse_chain(R14)
    # Verify the reusable R14 trees before any copy. Nothing under R14 is written.
    old = {}
    for key, p in (("source", R14_SOURCE), ("tex", R14_TEX), ("venv", R14_VENV)):
        old[key] = inspect_tree(p)
    inputs_before = inspect_inputs()
    # Create only the fixed new run root and its descendants.
    e_root = RUN.parent
    no_reparse_chain(e_root)
    e_root.mkdir(parents=True, exist_ok=True)
    RUN.mkdir(parents=False, exist_ok=False)
    no_reparse_chain(RUN)
    for rel in ("home/AppData/Roaming", "home/AppData/Local", "tmp", "mpl",
                "xdg/cache", "xdg/config", "xdg/data", "python-userbase", "python-cache",
                "logs", "results", "guard-fixture", "outputs/native", "outputs/normalized",
                "outputs/candidates", "outputs/report", "source", "tex"):
        ensure_dir(RUN / rel, RUN, f"prepare directory {rel}")
    os.environ["TEMP"] = str(RUN / "tmp")
    os.environ["TMP"] = str(RUN / "tmp")
    os.environ["TMPDIR"] = str(RUN / "tmp")
    log_lines = [
        f"Round 15 E prepare at {now()}",
        f"gate={gate}",
        f"run_root={RUN}",
        f"old_source={old['source']}",
        f"old_tex={old['tex']}",
        f"old_venv={old['venv']}",
        "No R14 path is a write target. Copies are made only below this run root.",
    ]
    # Copy the approved data/source read-only. No cache from R14 is carried over.
    ignore = shutil.ignore_patterns(".git", "__pycache__", ".pytest_cache", "*.pyc", "texmath_cache.pkl")
    shutil.copytree(R14_SOURCE, R15_SOURCE, ignore=ignore)
    for name in ("TinyTeX", "texhome", "texmf-config", "texmf-var", "texmf-cache"):
        shutil.copytree(R14_TEX / name, R15_TEX / name)
    log_lines += [
        f"copied source to {R15_SOURCE} with ignore={ignore.__self__ if hasattr(ignore, '__self__') else ignore}",
        "copied TeX trees: TinyTeX, texhome, texmf-config, texmf-var, texmf-cache",
    ]
    if (R15_SOURCE / "data" / "p6" / "texmath_cache.pkl").exists():
        raise Refusal("R15 copy unexpectedly contains data/p6/texmath_cache.pkl")
    new = {}
    for key, p in (("source", R15_SOURCE), ("tex", R15_TEX)):
        new[key] = inspect_tree(p)
    if not (R15_SOURCE / "data" / "p3").is_dir():
        raise Refusal("R15 source copy has no data/p3")
    presets = sorted(p.name.removeprefix("preset_") for p in (R15_SOURCE / "data" / "p3").iterdir()
                     if p.name.startswith("preset_") and p.is_dir() and (p / "gen.pkl").is_file())
    if len(presets) != 15:
        raise Refusal(f"expected 15 preset hands, found {len(presets)}")
    env = build_env()
    manifest = {
        "round": 15, "line": "E", "prepared_at": now(), "gate": gate,
        "paths": {
            "repo": str(REPO), "run_root": str(RUN), "r14_root": str(R14),
            "r14_source_readonly": str(R14_SOURCE), "r14_venv_readonly": str(R14_VENV),
            "r15_source_copy": str(R15_SOURCE), "r15_tex_copy": str(R15_TEX),
            "r15_python": str(R14_PY), "r15_pandoc_readonly": str(R14_PANDOC),
        },
        "old_tree": old, "new_tree": new, "inputs": inputs_before,
        "presets": presets, "preset_count": len(presets),
        "env": env, "writable_env_keys": list(WRITABLE_ENV_KEYS),
        "copied_from_r14": [
            "source/holograph (excluding .git, __pycache__, .pytest_cache, *.pyc, texmath_cache.pkl)",
            "tex/TinyTeX", "tex/texhome", "tex/texmf-config", "tex/texmf-var", "tex/texmf-cache",
        ],
        "formula_cache_before_first_render": "absent by construction",
        "r14_spec": "venv can write pyc under its site-packages if invoked without -B; always use -B/PYTHONDONTWRITEBYTECODE=1",
    }
    write_json(ISOLATION, manifest)
    write_json(PREPARED, {"prepared_at": manifest["prepared_at"], "gate": gate,
                          "preset_count": len(presets), "run_root": str(RUN)})
    (RUN / "logs" / "prepare.log").write_text("\n".join(log_lines) + "\n", encoding="utf-8")
    print(json.dumps({"prepared": True, "run_root": str(RUN), "presets": len(presets),
                      "old_source_files": old["source"]["files"], "old_tex_files": old["tex"]["files"],
                      "old_venv_files": old["venv"]["files"]}, ensure_ascii=False))
    return 0


def build_env() -> dict[str, str]:
    """Return a constructed child environment with every writable path in RUN."""
    if not RUN.is_dir():
        # For prepare, the manifest calls this after RUN exists. read-only constants are enough.
        raise Refusal("RUN is not prepared")
    system_root = os.environ.get("SystemRoot") or os.environ.get("WINDIR")
    if not system_root:
        raise Refusal("SystemRoot is missing; cannot construct a safe Windows child environment")
    sys32 = os.path.join(system_root, "System32")
    env: dict[str, str] = {
        "SystemRoot": system_root, "WINDIR": system_root,
        "COMSPEC": os.environ.get("COMSPEC", os.path.join(sys32, "cmd.exe")),
        "PATHEXT": os.environ.get("PATHEXT", ".COM;.EXE;.BAT;.CMD"),
        "OS": "Windows_NT",
        "PATH": ";".join([str(R15_TEXBIN), sys32, system_root]),
        "HOME": str(RUN / "home"), "USERPROFILE": str(RUN / "home"),
        "APPDATA": str(RUN / "home" / "AppData" / "Roaming"),
        "LOCALAPPDATA": str(RUN / "home" / "AppData" / "Local"),
        "TEMP": str(RUN / "tmp"), "TMP": str(RUN / "tmp"), "TMPDIR": str(RUN / "tmp"),
        "MPLCONFIGDIR": str(RUN / "mpl"), "MPLBACKEND": "Agg",
        "XDG_CACHE_HOME": str(RUN / "xdg" / "cache"),
        "XDG_CONFIG_HOME": str(RUN / "xdg" / "config"),
        "XDG_DATA_HOME": str(RUN / "xdg" / "data"),
        "PYTHONDONTWRITEBYTECODE": "1", "PYTHONNOUSERSITE": "1",
        "PYTHONUTF8": "1", "PYTHONIOENCODING": "utf-8",
        "PYTHONPYCACHEPREFIX": str(RUN / "python-cache"),
        "PYTHONUSERBASE": str(RUN / "python-userbase"),
        "PYTHONPATH": str(R15_SOURCE),
        "HOLOGRAPH_HOME": str(R15_SOURCE),
        "FN_TEXBIN": str(R15_TEXBIN), "FN_PANDOC": str(R14_PANDOC),
        "TEXMFHOME": str(R15_TEXHOME), "TEXMFCONFIG": str(RUN / "tex" / "texmf-config"),
        "TEXMFVAR": str(RUN / "tex" / "texmf-var"), "TEXMFCACHE": str(RUN / "tex" / "texmf-cache"),
        "HF_HUB_OFFLINE": "1", "TRANSFORMERS_OFFLINE": "1", "HF_DATASETS_OFFLINE": "1",
        "PIP_NO_INDEX": "1", "PIP_DISABLE_PIP_VERSION_CHECK": "1", "DO_NOT_TRACK": "1",
    }
    for k in WRITABLE_ENV_KEYS:
        p = require_under(Path(env[k]), RUN, f"child {k}")
        if k in ("HOLOGRAPH_HOME", "FN_TEXBIN", "TEXMFHOME", "TEXMFCONFIG", "TEXMFVAR", "TEXMFCACHE"):
            if not p.exists():
                raise Refusal(f"required child path missing: {k}={p}")
    if not under(R14_PANDOC, R14_VENV):
        raise Refusal("pandoc path is not in the approved R14 read-only venv")
    no_reparse_chain(R14_PANDOC)
    if not R14_PY.is_file() or not under(R14_PY, R14_VENV):
        raise Refusal("R14 python is not the expected read-only venv binary")
    no_reparse_chain(R14_PY)
    return env


def configure_self_env() -> None:
    """Keep this helper process's own temp/XDG settings inside the run once it exists."""
    if not RUN.is_dir():
        return
    for key, rel in (("TEMP", "tmp"), ("TMP", "tmp"), ("TMPDIR", "tmp"),
                     ("MPLCONFIGDIR", "mpl"), ("XDG_CACHE_HOME", "xdg/cache"),
                     ("XDG_CONFIG_HOME", "xdg/config"), ("XDG_DATA_HOME", "xdg/data"),
                     ("HOME", "home"), ("USERPROFILE", "home"),
                     ("APPDATA", "home/AppData/Roaming"), ("LOCALAPPDATA", "home/AppData/Local")):
        os.environ[key] = str(RUN / rel)
    os.environ["PYTHONDONTWRITEBYTECODE"] = "1"
    os.environ["PYTHONNOUSERSITE"] = "1"
    os.environ["MPLBACKEND"] = "Agg"


def _crop_page(page):
    """Return a centered 3:4 vertical clip and its source margin in points."""
    import fitz
    r = page.rect
    wanted_h = r.width * 4.0 / 3.0
    if r.height <= wanted_h + 0.5:
        raise Refusal(f"source page is not tall enough for a 3:4 vertical crop: {r}")
    margin = (r.height - wanted_h) / 2.0
    clip = fitz.Rect(r.x0, r.y0 + margin, r.x1, r.y1 - margin)
    return clip, margin


def _ink_bbox(page, margin_pt: float) -> dict:
    """Check, at 300 dpi, that the centered 3:4 crop removes no dark ink."""
    from PIL import Image
    pix = page.get_pixmap(dpi=300, colorspace=__import__("fitz").csGRAY, alpha=False)
    im = Image.frombytes("L", (pix.width, pix.height), pix.samples)
    mask = im.point(lambda v: 255 if v < 128 else 0)
    bbox = mask.getbbox()
    if bbox is None:
        raise Refusal("page has no dark ink; refusing to normalise a blank page")
    margin_px = margin_pt / 72.0 * 300.0
    top_ok = bbox[1] >= margin_px
    bottom_ok = bbox[3] <= pix.height - margin_px
    rec = {
        "page_px_300dpi": [pix.width, pix.height],
        "ink_bbox_px": list(bbox),
        "margin_pt": round(margin_pt, 4),
        "margin_px_300dpi": round(margin_px, 3),
        "ink_above_crop": bool(top_ok), "ink_below_crop": bool(bottom_ok),
        "crop_safe": bool(top_ok and bottom_ok),
    }
    if not rec["crop_safe"]:
        raise Refusal(f"3:4 crop would cut ink: {rec}")
    return rec


def normalise_pages(page_specs: list[tuple[Path, int]], dst_pdf: Path, png_paths: list[Path]) -> dict:
    """Place source PDF pages into exact 3:4 (576x768 pt) pages, uniformly, then
    rasterise at exactly 1536x2048. The only geometry change is removing equal
    blank top/bottom margins; no horizontal crop and no non-uniform scaling."""
    import fitz
    if len(page_specs) != len(png_paths):
        raise Refusal("page_specs/png_paths count mismatch")
    dst_pdf = require_under(dst_pdf, RUN / "outputs", "normalised PDF")
    for p in png_paths:
        require_under(p, RUN / "outputs", "normalised PNG")
    dst_pdf.parent.mkdir(parents=True, exist_ok=True)
    for p in png_paths:
        p.parent.mkdir(parents=True, exist_ok=True)
    out = fitz.open()
    records = []
    try:
        for src_path, pno in page_specs:
            require_under(src_path, RUN / "outputs" / "native", "native PDF input")
            with fitz.open(str(src_path)) as src:
                if pno < 0 or pno >= src.page_count:
                    raise Refusal(f"page {pno} out of range for {src_path}")
                page = src[pno]
                clip, margin = _crop_page(page)
                ink = _ink_bbox(page, margin)
                rec = {
                    "source": str(src_path), "source_page": pno + 1,
                    "source_rect_pt": [round(page.rect.width, 3), round(page.rect.height, 3)],
                    "clip_pt": [round(clip.x0, 4), round(clip.y0, 4), round(clip.x1, 4), round(clip.y1, 4)],
                    **ink,
                }
                newpage = out.new_page(width=TARGET_PDF_W, height=TARGET_PDF_H)
                newpage.show_pdf_page(fitz.Rect(0, 0, TARGET_PDF_W, TARGET_PDF_H), src, pno,
                                     clip=clip, keep_proportion=True)
                records.append(rec)
        out.save(str(dst_pdf), garbage=3, deflate=True)
    finally:
        out.close()
    rendered = []
    try:
        with fitz.open(str(dst_pdf)) as doc:
            if doc.page_count != len(page_specs):
                raise Refusal("normalised PDF page count mismatch")
            for i, page in enumerate(doc):
                rr = page.rect
                if round(rr.width, 3) != TARGET_PDF_W or round(rr.height, 3) != TARGET_PDF_H:
                    raise Refusal(f"normalised PDF page is not 3:4: {rr}")
                pix = page.get_pixmap(dpi=TARGET_DPI, alpha=False)
                if (pix.width, pix.height) != TARGET_PNG:
                    raise Refusal(f"normalised PNG is not 1536x2048: {(pix.width, pix.height)}")
                pix.save(str(png_paths[i]))
                rendered.append({"path": str(png_paths[i]), "width": pix.width, "height": pix.height,
                                 "bytes": png_paths[i].stat().st_size})
    except Exception:
        raise
    return {
        "pdf": {"path": str(dst_pdf), "bytes": dst_pdf.stat().st_size, "sha256": sha256(dst_pdf)},
        "pages": records, "png": rendered, "target_pdf_pt": [TARGET_PDF_W, TARGET_PDF_H],
        "target_png": list(TARGET_PNG), "uniform_scale": True,
        "geometry": "centered vertical crop from 595.276x841.89 A4 to 210x280 mm (3:4); no horizontal crop",
    }


def make_preview(png: Path, jpg: Path, size: tuple[int, int]) -> dict:
    from PIL import Image
    require_under(png, RUN / "outputs", "preview source")
    jpg = require_under(jpg, RUN / "outputs", "preview output")
    jpg.parent.mkdir(parents=True, exist_ok=True)
    with Image.open(png) as im:
        im = im.convert("RGB").resize(size, Image.Resampling.LANCZOS)
        im.save(jpg, "JPEG", quality=90, optimize=True)
    return {"path": str(jpg), "width": size[0], "height": size[1], "bytes": jpg.stat().st_size}


def contact_sheet(order: list[str], sources: dict[str, Path], dst: Path) -> dict:
    from PIL import Image, ImageDraw, ImageFont
    font_candidates = [
        REPO / "target-round12" / "E" / "venv" / "Lib" / "site-packages" / "matplotlib" / "mpl-data" / "fonts" / "ttf" / "DejaVuSans.ttf",
        REPO / "target-round12" / "E" / "venv" / "Lib" / "site-packages" / "matplotlib" / "mpl-data" / "fonts" / "ttf" / "DejaVuSans-Bold.ttf",
    ]
    title_font = next((p for p in font_candidates if p.is_file()), None)
    if title_font is None:
        raise Refusal("DejaVu font for the local contact sheet was not found")
    bold_path = font_candidates[1]
    col_w, col_h = 288, 384
    cols, gap, margin = 5, 18, 24
    header_h, label_h, bottom = 88, 42, 26
    rows = (len(order) + cols - 1) // cols
    W = margin * 2 + cols * col_w + (cols - 1) * gap
    H = header_h + rows * (col_h + label_h) + (rows - 1) * gap + bottom
    canvas = Image.new("RGB", (W, H), (244, 241, 233))
    draw = ImageDraw.Draw(canvas)
    draw.text((margin, 18), "R15 E · Holograph preset screen", font=ImageFont.truetype(str(bold_path), 30), fill=(21, 59, 55))
    draw.text((margin, 55), "Lines 2-4 + four formulas · every page shown at the same 3:4 / 1536x2048 comparison scale",
              font=ImageFont.truetype(str(title_font), 16), fill=(85, 95, 95))
    for i, name in enumerate(order):
        r, c = divmod(i, cols)
        x = margin + c * (col_w + gap)
        y = header_h + r * (col_h + label_h + gap)
        with Image.open(sources[name]) as im:
            tile = im.convert("RGB").resize((col_w, col_h), Image.Resampling.LANCZOS)
        canvas.paste(tile, (x, y))
        col = (183, 121, 31) if name == "neat" else (150, 145, 132)
        width = 3 if name == "neat" else 1
        draw.rectangle([x - 1, y - 1, x + col_w, y + col_h], outline=col, width=width)
        label = "neat  ·  R14 sample D" if name == "neat" else name
        font = ImageFont.truetype(str(bold_path), 16 if name == "neat" else 18)
        bbox = draw.textbbox((0, 0), label, font=font)
        draw.text((x + (col_w - (bbox[2] - bbox[0])) / 2, y + col_h + 10), label, font=font,
                  fill=(112, 70, 10) if name == "neat" else (45, 55, 58))
    dst = require_under(dst, RUN / "outputs", "contact sheet")
    dst.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(dst)
    return {"path": str(dst), "width": W, "height": H, "bytes": dst.stat().st_size, "order": order,
            "tile_px": [col_w, col_h], "source_scale": "1536x2048 -> 288x384, uniform LANCZOS"}


def crop_box(src: Path, dst: Path, box: tuple[int, int, int, int], scale: int = 1) -> dict:
    from PIL import Image
    require_under(src, RUN, "crop source")
    dst = require_under(dst, RUN, "crop output")
    dst.parent.mkdir(parents=True, exist_ok=True)
    with Image.open(src) as im:
        if box[0] < 0 or box[1] < 0 or box[2] > im.width or box[3] > im.height or box[2] <= box[0] or box[3] <= box[1]:
            raise Refusal(f"crop box outside image: {box} for {im.size}")
        c = im.crop(box).convert("RGB")
        if scale != 1:
            c = c.resize((c.width * scale, c.height * scale), Image.Resampling.LANCZOS)
        c.save(dst)
        return {"path": str(dst), "box": list(box), "scale": scale, "width": c.width, "height": c.height,
                "bytes": dst.stat().st_size, "sha256": sha256(dst)}


def detail_contact_sheet(order: list[str], sources: dict[str, Path], dst: Path) -> dict:
    from PIL import Image, ImageDraw, ImageFont
    base = REPO / "target-round12" / "E" / "venv" / "Lib" / "site-packages" / "matplotlib" / "mpl-data" / "fonts" / "ttf"
    regular = base / "DejaVuSans.ttf"
    bold = base / "DejaVuSans-Bold.ttf"
    if not regular.is_file() or not bold.is_file():
        raise Refusal("DejaVu font for the local detail sheet was not found")
    tile_w, tile_h = 720, 520
    cols, gap, margin = 3, 20, 24
    header_h, label_h, bottom = 92, 42, 26
    rows = (len(order) + cols - 1) // cols
    W = margin * 2 + cols * tile_w + (cols - 1) * gap
    H = header_h + rows * (tile_h + label_h) + (rows - 1) * gap + bottom
    canvas = Image.new("RGB", (W, H), (244, 241, 233))
    draw = ImageDraw.Draw(canvas)
    draw.text((margin, 18), "R15 E · Holograph preset details (same window, 1:1)", font=ImageFont.truetype(str(bold), 30), fill=(21, 59, 55))
    draw.text((margin, 57), "Source pages are 3:4 / 1536x2048; these are the same 720x520 crop coordinates, not independently scaled.",
              font=ImageFont.truetype(str(regular), 16), fill=(85, 95, 95))
    for i, name in enumerate(order):
        r, c = divmod(i, cols)
        x = margin + c * (tile_w + gap)
        y = header_h + r * (tile_h + label_h + gap)
        with Image.open(sources[name]) as im:
            if im.size != (tile_w, tile_h):
                raise Refusal(f"detail crop has unexpected size {im.size}: {sources[name]}")
            canvas.paste(im.convert("RGB"), (x, y))
        col = (183, 121, 31) if name == "neat" else (150, 145, 132)
        draw.rectangle([x - 1, y - 1, x + tile_w, y + tile_h], outline=col, width=3 if name == "neat" else 1)
        label = "neat  ·  R14 sample D" if name == "neat" else name
        draw.text((x + 10, y + tile_h + 9), label, font=ImageFont.truetype(str(bold), 17),
                  fill=(112, 70, 10) if name == "neat" else (45, 55, 58))
    dst = require_under(dst, RUN, "detail contact sheet")
    dst.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(dst)
    return {"path": str(dst), "width": W, "height": H, "bytes": dst.stat().st_size, "order": order,
            "tile_px": [tile_w, tile_h], "same_window_1to1": True}


def analyze_log(text: str) -> dict:
    lines = text.splitlines()
    tex_errors = [ln for ln in lines if ln.startswith("TeX error:")]
    fallback = [ln for ln in lines if ln.startswith("TeX could not set a formula, using mathtext:")]
    no_math = [ln for ln in lines if ln.startswith("mathtext cannot either, formula left out:")]
    borrow = [ln for ln in lines if "borrowed from another preset:" in ln]
    left = [ln for ln in lines if "they are left out:" in ln]
    cannot = [ln for ln in lines if ln.startswith("cannot write:")]
    no_hand = [ln for ln in lines if ln.startswith("no handwriting for ")]
    warnings = [ln for ln in lines if ln.startswith("warning:")]
    generated = [ln for ln in lines if ln.startswith("generated ")]
    pages = re.findall(r"(\d+) page\(s\):", text)
    return {
        "pages_reported": int(pages[-1]) if pages else None,
        "tex_errors": len(tex_errors), "tex_errors_sample": tex_errors[:12],
        "mathtext_fallback": len(fallback), "mathtext_fallback_sample": fallback[:12],
        "mathtext_left_out": len(no_math), "mathtext_left_out_sample": no_math[:12],
        "chinese_borrowed": borrow, "chinese_not_in_any_library": left,
        "cannot_write": cannot, "missing_handwriting": no_hand,
        "warnings": warnings[:30], "generated": generated[:20],
    }


def presets_now() -> list[str]:
    if not R15_SOURCE.is_dir():
        raise Refusal("run is not prepared: no source copy")
    return sorted(p.name.removeprefix("preset_") for p in (R15_SOURCE / "data" / "p3").iterdir()
                  if p.name.startswith("preset_") and p.is_dir() and (p / "gen.pkl").is_file())


def render_one(preset: str, input_name: str, name: str, force: bool = False) -> dict:
    if not PREPARED.is_file():
        raise Refusal("run is not prepared")
    allp = presets_now()
    if preset not in allp:
        raise Refusal(f"preset not available: {preset}")
    if not re.fullmatch(r"[A-Za-z0-9._-]+", name):
        raise Refusal("output name has invalid characters")
    src_input = require_under(INPUTS / input_name, INPUTS, "input")
    if not src_input.is_file() or is_reparse(src_input):
        raise Refusal(f"input missing or a reparse point: {src_input}")
    native_root = ensure_dir(RUN / "outputs" / "native", RUN, "native outputs")
    out_dir = ensure_dir(native_root / name, RUN, "render output directory")
    prefix = out_dir / name
    log_path = ensure_dir(RUN / "logs" / "renders", RUN, "render logs") / f"{name}.log"
    meta_path = RUN / "logs" / "renders" / f"{name}.json"
    if not force and meta_path.exists():
        raise Refusal(f"render record already exists (refusing silent overwrite): {name}")
    env = build_env()
    cmd = [str(R14_PY), "-B", "-m", "holograph", "render", str(src_input),
           "--hand", f"preset:{preset}", "--paper", "ruled_cream",
           "--look", "ipad", "pdf", "--out", str(prefix), "--seed", "20261231"]
    t0 = time.perf_counter()
    with open(log_path, "wb") as log:
        proc = subprocess.run(cmd, cwd=str(R15_SOURCE), env=env, stdout=log,
                              stderr=subprocess.STDOUT, timeout=900)
    dt = time.perf_counter() - t0
    text = log_path.read_text(encoding="utf-8", errors="replace")
    analysis = analyze_log(text)
    files = []
    for p in sorted(out_dir.iterdir()):
        if p.is_file() and p.name.startswith(name):
            files.append({"name": p.name, "bytes": p.stat().st_size, "sha256": sha256(p)})
    meta = {
        "name": name, "preset": preset, "input": input_name,
        "input_sha256": sha256(src_input), "finished_at": now(),
        "exit_code": proc.returncode, "wall_seconds": round(dt, 3),
        "command": cmd, "cwd": str(R15_SOURCE), "log": str(log_path),
        "output_dir": str(out_dir), "files": files, "analysis": analysis,
        "cache_after_render": {
            "path": str(R15_SOURCE / "data" / "p6" / "texmath_cache.pkl"),
            "exists": (R15_SOURCE / "data" / "p6" / "texmath_cache.pkl").exists(),
        },
    }
    write_json(meta_path, meta)
    if proc.returncode != 0:
        raise Refusal(f"Holograph render failed for {preset} {input_name}, exit {proc.returncode}; see {log_path}")
    expected_pdf = out_dir / f"{name}.pdf"
    expected_png = out_dir / f"{name}_1_ipad.png"
    if not expected_pdf.is_file() or not expected_png.is_file():
        raise Refusal(f"render exit 0 but expected PDF/PNG missing: {name}; files={[f['name'] for f in files]}")
    print(f"OK {name}: {dt:.2f}s pages={analysis['pages_reported']} "
          f"borrow={len(analysis['chinese_borrowed'])} missing_hand={len(analysis['missing_handwriting'])} "
          f"tex_fallback={analysis['mathtext_fallback']}")
    return meta


def cmd_render(args: argparse.Namespace) -> int:
    check_gate()
    meta = render_one(args.preset, args.input, args.name, args.force)
    print(json.dumps({"name": meta["name"], "exit_code": meta["exit_code"],
                      "wall_seconds": meta["wall_seconds"], "analysis": meta["analysis"]},
                     ensure_ascii=False))
    return 0


def cmd_batch_thumbs(_args: argparse.Namespace) -> int:
    gate = check_gate()
    if not PREPARED.is_file():
        raise Refusal("not prepared")
    out = []
    for preset in presets_now():
        out.append(render_one(preset, "screen-lines2-4.md", f"screen-{preset}"))
    summary = {
        "generated_at": now(), "gate": gate,
        "input": "screen-lines2-4.md",
        "preset_count_in_data": len(presets_now()),
        "renders": out,
        "ok": sum(1 for x in out if x["exit_code"] == 0),
    }
    write_json(RUN / "results" / "screening-renders.json", summary)
    print(f"rendered {len(out)} presets; exit0={summary['ok']}")
    return 0


def cmd_guard_check(_args: argparse.Namespace) -> int:
    gate = check_gate()
    if not PREPARED.is_file():
        raise Refusal("not prepared")
    fixture = ensure_dir(RUN / "guard-fixture", RUN, "guard fixture")
    synthetic = fixture / "synthetic" / "escape"
    # A lexical path starting inside the run but escaping it; no I/O on that target.
    escape = synthetic / ".." / ".." / ".." / ".." / "round15-escape-not-created"
    results = []
    try:
        require_under(escape, RUN, "synthetic escape")
        results.append({"case": "synthetic_escape", "accepted": True})
    except Refusal as exc:
        results.append({"case": "synthetic_escape", "accepted": False, "reason": str(exc)})
    # An output path inside the run but outside the declared output subtree must also be refused.
    bad_out = fixture / "not-an-output-file.txt"
    try:
        ensure_dir(bad_out, RUN / "outputs", "output only below outputs")
        results.append({"case": "wrong_output_subtree", "accepted": True})
    except Refusal as exc:
        results.append({"case": "wrong_output_subtree", "accepted": False, "reason": str(exc)})
    # Verify no banned child env path is outside the run.
    env = build_env()
    env_outside = {k: env.get(k) for k in WRITABLE_ENV_KEYS if k not in env or not under(Path(env[k]), RUN)}
    files_created = [str(p.relative_to(RUN)) for p in fixture.rglob("*") if p.is_file()]
    report = {
        "generated_at": now(), "gate": gate, "run_root": str(RUN),
        "synthetic_base": str(synthetic), "synthetic_escape_target": str(escape),
        "results": results, "all_rejected": all(not x["accepted"] for x in results),
        "writable_env_outside": env_outside, "all_writable_env_inside": not env_outside,
        "files_created_in_fixture": files_created,
        "no_outside_path_was_touched": not escape.exists(),
        "note": "The synthetic escape starts below guard-fixture and uses '..' components; the guard rejects it lexically before any filesystem write. No real user directory path is used.",
    }
    write_json(RUN / "logs" / "guard-check.json", report)
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if report["all_rejected"] and report["all_writable_env_inside"] else 3


def cmd_normalize_thumbs(_args: argparse.Namespace) -> int:
    gate = check_gate()
    if not PREPARED.is_file():
        raise Refusal("not prepared")
    screen_file = RUN / "results" / "screening-renders.json"
    if not screen_file.is_file():
        raise Refusal("screening renders summary is missing")
    screen = json.loads(screen_file.read_text(encoding="utf-8"))
    names = presets_now()
    native_root = ensure_dir(RUN / "outputs" / "native", RUN, "native outputs")
    out_dir = ensure_dir(RUN / "outputs" / "normalized" / "thumbs", RUN, "normalised thumbs")
    prev_dir = ensure_dir(out_dir / "previews", RUN, "thumb previews")
    results = {}
    for name in names:
        src = require_under(native_root / f"screen-{name}" / f"screen-{name}.pdf",
                            RUN / "outputs" / "native", "screen native PDF")
        dst_pdf = out_dir / f"{name}.pdf"
        dst_png = out_dir / f"{name}.png"
        info = normalise_pages([(src, 0)], dst_pdf, [dst_png])
        info["preview"] = make_preview(dst_png, prev_dir / f"{name}.jpg", (480, 640))
        results[name] = info
    order = [n for n in SCREEN_ORDER if n in results]
    if set(order) != set(names):
        raise Refusal(f"screen order does not match available presets: order={order} names={names}")
    sheet = contact_sheet(order, {n: out_dir / f"{n}.png" for n in order},
                          RUN / "outputs" / "contact" / "preset-contact-sheet.png")
    # Summarise the actual render records; never infer "no missing" from a zero UI count.
    by_name = {r["name"]: r for r in screen.get("renders", [])}
    rows = []
    for name in order:
        rec = by_name.get(f"screen-{name}")
        if not rec:
            raise Refusal(f"render record missing for {name}")
        an = rec["analysis"]
        rows.append({
            "preset": name, "render_exit": rec["exit_code"], "wall_seconds": rec["wall_seconds"],
            "pages": an.get("pages_reported"), "borrowed_lines": an.get("chinese_borrowed", []),
            "missing_chinese_lines": an.get("chinese_not_in_any_library", []),
            "cannot_write": an.get("cannot_write", []), "missing_handwriting": an.get("missing_handwriting", []),
            "tex_errors": an.get("tex_errors"), "mathtext_fallback": an.get("mathtext_fallback"),
        })
    summary = {
        "generated_at": now(), "gate": gate, "input": screen.get("input"),
        "input_sha256": input_sha("screen-lines2-4.md"),
        "preset_count_in_data": len(names), "usable_presets": sum(1 for x in rows if x["render_exit"] == 0 and x["pages"] == 1),
        "borrowed_presets": [x["preset"] for x in rows if x["borrowed_lines"]],
        "missing_chinese_presets": [x["preset"] for x in rows if x["missing_chinese_lines"] or x["cannot_write"]],
        "missing_handwriting_presets": [x["preset"] for x in rows if x["missing_handwriting"]],
        "mathtext_fallback_presets": [x["preset"] for x in rows if x["mathtext_fallback"]],
        "tex_error_total": sum(x["tex_errors"] or 0 for x in rows),
        "rows": rows, "normalised": results, "contact_sheet": sheet,
        "normalisation": "native A4 PDF -> centered 3:4 crop (remove equal blank top/bottom margins) -> 576x768 pt PDF -> 192 dpi 1536x2048 PNG; uniform scale, no stretch",
    }
    write_json(RUN / "results" / "screening.json", summary)
    print(json.dumps({k: summary[k] for k in ("preset_count_in_data", "usable_presets", "borrowed_presets",
                                              "missing_chinese_presets", "missing_handwriting_presets",
                                              "mathtext_fallback_presets", "tex_error_total")}, ensure_ascii=False))
    print(f"contact sheet: {sheet['path']} ({sheet['width']}x{sheet['height']})")
    return 0


def parse_preset_list(values: list[str]) -> list[str]:
    names = [v.strip() for v in values if v.strip()]
    if len(set(names)) != len(names):
        raise Refusal("duplicate preset in selection")
    if not (2 <= len(names) <= 3):
        raise Refusal("selection must contain 2 or 3 presets")
    available = presets_now()
    bad = [n for n in names if n not in available]
    if bad:
        raise Refusal(f"unknown preset(s): {bad}")
    return names


def cmd_render_candidates(args: argparse.Namespace) -> int:
    gate = check_gate()
    if not PREPARED.is_file():
        raise Refusal("not prepared")
    names = parse_preset_list(args.presets)
    records = {}
    for name in names:
        records[name] = {
            "section1": render_one(name, "section1.md", f"full-{name}-s1", args.force),
            "section2": render_one(name, "section2.md", f"full-{name}-s2", args.force),
        }
    write_json(RUN / "results" / "candidate-renders.json",
               {"generated_at": now(), "gate": gate, "presets": names, "records": records})
    print("candidate renders complete:", ", ".join(names))
    return 0


def cmd_compose_candidates(args: argparse.Namespace) -> int:
    gate = check_gate()
    if not PREPARED.is_file():
        raise Refusal("not prepared")
    import fitz
    names = parse_preset_list(args.presets)
    native_root = ensure_dir(RUN / "outputs" / "native", RUN, "native outputs")
    out_dir = ensure_dir(RUN / "outputs" / "candidates", RUN, "candidate outputs")
    prev_dir = ensure_dir(out_dir / "previews", RUN, "candidate previews")
    results = {}
    for name in names:
        specs = []
        counts = {}
        for tag in ("s1", "s2"):
            src = require_under(native_root / f"full-{name}-{tag}" / f"full-{name}-{tag}.pdf",
                                RUN / "outputs" / "native", "candidate native PDF")
            with fitz.open(str(src)) as doc:
                counts[tag] = doc.page_count
                specs.extend((src, i) for i in range(doc.page_count))
        dst_pdf = out_dir / f"{name}.pdf"
        pngs = [out_dir / f"{name}-page{i + 1}.png" for i in range(len(specs))]
        info = normalise_pages(specs, dst_pdf, pngs)
        info["source_pages"] = counts
        info["previews"] = [make_preview(png, prev_dir / f"{name}-page{i + 1}.jpg", (768, 1024))
                            for i, png in enumerate(pngs)]
        results[name] = info
        print(f"candidate {name}: pages={len(specs)} sources={counts} pdf={dst_pdf.stat().st_size} B")
    write_json(RUN / "results" / "candidates.json",
               {"generated_at": now(), "gate": gate, "presets": names, "documents": results})
    return 0


def copy_asset(src: Path, dst: Path, source_root: Path, label: str) -> dict:
    src = require_under(src, source_root, f"{label} source")
    if not src.is_file():
        raise Refusal(f"{label} source is missing: {src}")
    dst = require_under(dst, RUN / "report" / "assets", f"{label} destination")
    dst.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(src, dst)
    return {"source": str(src), "asset": str(dst.relative_to(RUN / "report")),
            "bytes": dst.stat().st_size, "sha256": sha256(dst)}


def cmd_build_assets(_args: argparse.Namespace) -> int:
    gate = check_gate()
    if not PREPARED.is_file():
        raise Refusal("not prepared")
    report_root = ensure_dir(RUN / "report", RUN, "report root")
    assets = ensure_dir(report_root / "assets", RUN, "report assets")
    for sub in ("thumbs/full", "thumbs/preview", "thumbs/detail", "candidates/full",
                "candidates/preview", "details", "reference"):
        ensure_dir(assets / sub, RUN, f"report asset {sub}")
    thumbs = {}
    normalized = RUN / "outputs" / "normalized" / "thumbs"
    normalized_root = RUN / "outputs" / "normalized" / "thumbs"
    order = [n for n in SCREEN_ORDER if (normalized / f"{n}.png").is_file()]
    if len(order) != 15:
        raise Refusal("normalised thumbnail set is incomplete")
    for name in order:
        thumbs[name] = {
            "full_png": copy_asset(normalized / f"{name}.png", assets / "thumbs" / "full" / f"{name}.png",
                                   normalized_root, "thumbnail PNG"),
            "full_pdf": copy_asset(normalized / f"{name}.pdf", assets / "thumbs" / "full" / f"{name}.pdf",
                                   normalized_root, "thumbnail PDF"),
            "preview": copy_asset(normalized / "previews" / f"{name}.jpg",
                                  assets / "thumbs" / "preview" / f"{name}.jpg", normalized_root, "thumbnail preview"),
        }
        thumbs[name]["detail"] = crop_box(normalized / f"{name}.png",
                                          assets / "thumbs" / "detail" / f"{name}.png",
                                          (40, 40, 760, 560), 1)
    contact_src = RUN / "outputs" / "contact" / "preset-contact-sheet.png"
    contact = copy_asset(contact_src, assets / "preset-contact-sheet.png", contact_src.parent, "full-page contact sheet")
    detail_sheet_path = RUN / "outputs" / "contact" / "preset-detail-contact-sheet.png"
    detail_sheet = detail_contact_sheet(order, {n: assets / "thumbs" / "detail" / f"{n}.png" for n in order},
                                        detail_sheet_path)
    detail_sheet_asset = copy_asset(detail_sheet_path, assets / "preset-detail-contact-sheet.png",
                                    detail_sheet_path.parent, "detail contact sheet")
    cand_summary = json.loads((RUN / "results" / "candidates.json").read_text(encoding="utf-8"))
    candidates = {}
    for name in cand_summary["presets"]:
        cdir = RUN / "outputs" / "candidates"
        c = {
            "pdf": copy_asset(cdir / f"{name}.pdf", assets / "candidates" / "full" / f"{name}.pdf",
                              cdir, "candidate PDF"),
            "pages": [],
            "previews": [],
            "details": {},
        }
        page_no = 1
        while (cdir / f"{name}-page{page_no}.png").is_file():
            c["pages"].append(copy_asset(cdir / f"{name}-page{page_no}.png",
                                         assets / "candidates" / "full" / f"{name}-page{page_no}.png",
                                         cdir, "candidate page PNG"))
            prev = cdir / "previews" / f"{name}-page{page_no}.jpg"
            if prev.is_file():
                c["previews"].append(copy_asset(prev, assets / "candidates" / "preview" / f"{name}-page{page_no}.jpg",
                                                cdir, "candidate preview"))
            page_no += 1
        page2 = cdir / f"{name}-page2.png"
        if not page2.is_file():
            raise Refusal(f"candidate {name} has no page 2 for formula details")
        windows = {
            "nested-fraction": (40, 190, 760, 315),
            "definite-integral": (40, 400, 760, 575),
            "matrix": (40, 575, 760, 700),
            "piecewise": (40, 715, 760, 960),
        }
        for label, box in windows.items():
            one = crop_box(page2, assets / "details" / f"{name}-{label}-1x.png", box, 1)
            two = crop_box(page2, assets / "details" / f"{name}-{label}-2x.png", box, 2)
            c["details"][label] = {"box": list(box), "1x": one, "2x": two}
        candidates[name] = c
    refs = {}
    c_src = REPO / "target-round14" / "C" / "run-001" / "pages" / "coordA.png"
    d_src = REPO / "target-round14" / "E" / "run-001" / "outputs" / "holograph-r14" / "r14-main-p1-3x.png"
    refs["r14_sample_C"] = copy_asset(c_src, assets / "reference" / "r14-sample-C-coordA.png",
                                      REPO / "target-round14" / "C", "R14 sample C reference")
    refs["r14_sample_D"] = copy_asset(d_src, assets / "reference" / "r14-sample-D-neat.png",
                                      REPO / "target-round14" / "E", "R14 sample D reference")
    result = {"generated_at": now(), "gate": gate, "order": order, "thumbs": thumbs,
              "contact_sheet": contact, "detail_contact_sheet": {**detail_sheet, **detail_sheet_asset},
              "candidates": candidates, "references": refs}
    write_json(RUN / "results" / "report-assets.json", result)
    print(json.dumps({"report_assets": str(assets), "thumbnails": len(order),
                      "candidates": list(candidates), "references": list(refs),
                      "detail_sheet": detail_sheet["path"]}, ensure_ascii=False))
    return 0


def cmd_status(_args: argparse.Namespace) -> int:
    gate = check_gate()
    data = {"time": now(), "gate": gate, "prepared": PREPARED.is_file(),
            "run_exists": RUN.is_dir(),
            "presets": len(presets_now()) if R15_SOURCE.is_dir() else 0,
            "render_records": len(list((RUN / "logs" / "renders").glob("*.json"))) if (RUN / "logs" / "renders").is_dir() else 0}
    print(json.dumps(data, ensure_ascii=False))
    return 0


def cmd_audit(_args: argparse.Namespace) -> int:
    gate = check_gate()
    if not PREPARED.is_file() or not ISOLATION.is_file():
        raise Refusal("not prepared")
    manifest = json.loads(ISOLATION.read_text(encoding="utf-8"))
    old_before = manifest["old_tree"]
    old_after = {}
    for key, p in (("source", R14_SOURCE), ("tex", R14_TEX), ("venv", R14_VENV)):
        old_after[key] = inspect_tree(p)
    unchanged = {}
    for key in old_before:
        a = old_before[key]
        b = old_after[key]
        unchanged[key] = all(a.get(k) == b.get(k) for k in ("root", "files", "dirs", "bytes", "newest_mtime"))
    size = 0
    run_files = 0
    run_reparse = first_reparse(RUN)
    for dirpath, dirnames, filenames in os.walk(RUN, followlinks=False):
        for name in filenames:
            p = Path(dirpath) / name
            try:
                size += p.stat().st_size
                run_files += 1
            except OSError:
                pass
    inputs_after = inspect_inputs()
    inputs_same = all(inputs_after.get(k) == manifest["inputs"].get(k) for k in inputs_after)
    # The escape target used by guard-check is synthetic and must not exist.
    escape_absent = not (RUN.parent / "round15-escape-not-created").exists()
    result = {
        "generated_at": now(), "gate": gate, "run_root": str(RUN),
        "r14_unchanged": unchanged, "r14_all_unchanged": all(unchanged.values()),
        "r14_before": old_before, "r14_after": old_after,
        "run_reparse_point": run_reparse, "run_reparse_free": run_reparse is None,
        "synthetic_escape_absent": escape_absent,
        "inputs_unchanged": inputs_same,
        "run_files": run_files, "run_bytes": size,
        "note": "R14 is only read (sources, tex copy sources, venv interpreter and pandoc). No download, install, upload, training or external model call was performed by this line.",
    }
    write_json(RUN / "results" / "final-audit.json", result)
    print(json.dumps({k: result[k] for k in ("r14_all_unchanged", "r14_unchanged", "run_reparse_free",
                                              "synthetic_escape_absent", "inputs_unchanged", "run_files", "run_bytes")},
                     ensure_ascii=False))
    return 0 if all(unchanged.values()) and run_reparse is None and escape_absent and inputs_same else 4


def make_parser() -> argparse.ArgumentParser:
    ap = argparse.ArgumentParser(description="Round 15 E isolated Holograph preset screening")
    sub = ap.add_subparsers(dest="command", required=True)
    p = sub.add_parser("prepare", help="create the isolated run copy (must not already exist)")
    p.set_defaults(func=cmd_prepare)
    p = sub.add_parser("guard-check", help="synthetic path rejection and environment guard checks")
    p.set_defaults(func=cmd_guard_check)
    p = sub.add_parser("status", help="read-only state summary")
    p.set_defaults(func=cmd_status)
    p = sub.add_parser("audit", help="compare R14 read-only trees with the recorded baseline and audit the run")
    p.set_defaults(func=cmd_audit)
    p = sub.add_parser("render", help="render one preset/input pair")
    p.add_argument("--preset", required=True)
    p.add_argument("--input", required=True)
    p.add_argument("--name", required=True)
    p.add_argument("--force", action="store_true")
    p.set_defaults(func=cmd_render)
    p = sub.add_parser("batch-thumbs", help="render the screen input for all 15 presets")
    p.set_defaults(func=cmd_batch_thumbs)
    p = sub.add_parser("normalize-thumbs", help="make 3:4 1536x2048 thumbnails and the contact sheet")
    p.set_defaults(func=cmd_normalize_thumbs)
    p = sub.add_parser("render-candidates", help="render section 1 and section 2 for 2-3 finalists")
    p.add_argument("--presets", nargs="+", required=True)
    p.add_argument("--force", action="store_true")
    p.set_defaults(func=cmd_render_candidates)
    p = sub.add_parser("compose-candidates", help="compose the normalized 2-page candidate PDFs and PNGs")
    p.add_argument("--presets", nargs="+", required=True)
    p.set_defaults(func=cmd_compose_candidates)
    p = sub.add_parser("build-assets", help="copy gallery assets, make detail crops and contact sheets")
    p.set_defaults(func=cmd_build_assets)
    return ap


def main() -> int:
    ap = make_parser()
    args = ap.parse_args()
    try:
        configure_self_env()
        return args.func(args)
    except Refusal as exc:
        print(f"REFUSED: {exc}", file=sys.stderr)
        return 2
    except Exception:
        traceback.print_exc()
        return 1


if __name__ == "__main__":
    sys.exit(main())
