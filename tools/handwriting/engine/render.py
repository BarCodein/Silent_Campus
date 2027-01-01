#!/usr/bin/env python3
"""QuietCampus round-17 handwriting engine entry (Holograph native A/C/E).

Fixed CLI:
    render.py --input manuscript.md --out NEW_DIR --seed 0 --style C --cache WRITABLE_DIR

Primary styles are Holograph presets selected in round 16:
  A = neatest + C2 selection, C = native neatest (default), E = neatest + F2 selection.
The selected versions are not replaced by PenGPT/Md2Handwriting.  This entry keeps
Holograph's own XeLaTeX math effect, paper/look and three real presets.

The native CLI has no custom page-width control; this entry renders one native
Holograph job per H2 section (so H2 starts a page and H1 starts the first page),
then uniformly crops every native page to 3:4 and rasterises 1536x2048 PNGs.
The section PDF bytes are cached under the caller-owned --cache directory with a
stable JSON key (style, preset digest, seed, position, content/image digests,
dimensions, paper/looks/normalisation).  The manifest reports section-cache
hits/misses; block-level cache and E layout are not silently claimed.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import time
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parents[3]
ENGINE_DIR = Path(__file__).resolve().parent
DEFAULT_RUNTIME = ROOT / "target-round17/C/runtime-001"
STYLE_CONFIG_PATH = ENGINE_DIR / "styles.json"
UPSTREAM_COMMIT = "7fbcc3b5f348efe24975d41db6e64ebba867b465"
TARGET_PNG = (1536, 2048)
TARGET_PDF_PT = (576.0, 768.0)
TARGET_DPI = 192
INK_THRESHOLD = 128
CACHE_SCHEMA = "qc-handwriting-engine-section-cache-1"
CACHE_SUBDIR = "engine-r17-sections-v1"


class RenderFailure(Exception):
    def __init__(self, stage: str, message: str, line: int | None = None):
        super().__init__(message)
        self.stage = stage
        self.message = message
        self.line = line


@dataclass
class Section:
    index: int
    start_line: int
    end_line: int
    lines: list[str]
    formula_lines: list[int] = field(default_factory=list)
    image_records: list[dict] = field(default_factory=list)

    def markdown(self) -> bytes:
        return ("\n".join(self.lines) + "\n").encode("utf-8")


@dataclass
class Document:
    raw: bytes
    raw_sha256: str
    source_path: Path
    sections: list[Section]
    han_count: int
    formula_count: int
    image_count: int
    char_first_line: dict[str, int]
    formula_line_numbers: list[int]
    unique_han: int


def beijing_now() -> str:
    return datetime.now(timezone(timedelta(hours=8))).strftime("%Y-%m-%dT%H:%M:%S+08:00")


def sha256_bytes(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest().upper()


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def display_path(path: Path) -> str:
    path = Path(path).resolve()
    try:
        return str(path.relative_to(ROOT)).replace("\\", "/")
    except ValueError:
        return str(path).replace("\\", "/")


def is_cjk(char: str) -> bool:
    code = ord(char)
    return (0x3400 <= code <= 0x9FFF) or (0x20000 <= code <= 0x2A6DF) or (0x2A700 <= code <= 0x2EBEF)


def process_elapsed_seconds() -> float | None:
    try:
        import psutil
        return round(time.time() - psutil.Process().create_time(), 3)
    except Exception:
        return None


def load_style_config() -> tuple[dict, str]:
    try:
        raw = STYLE_CONFIG_PATH.read_bytes()
        config = json.loads(raw.decode("utf-8"))
    except Exception as error:
        raise RenderFailure("preflight", f"cannot load styles.json: {type(error).__name__}: {error}") from error
    styles = config.get("styles", {})
    if set(styles) != {"A", "C", "E"}:
        raise RenderFailure("preflight", "styles.json must define exactly A/C/E")
    default = config.get("default", "C")
    if default not in styles:
        raise RenderFailure("preflight", "styles.json default is not A/C/E")
    return config, sha256_bytes(raw)


# ---------------------------------------------------------------- Markdown

ALLOWED_PLAIN = re.compile(
    r'^[\u3400-\u9fff\u3000-\u303f\uff00-\uffefA-Za-z0-9 \t'
    r'.,;:!?()\-+/"\'\u2018\u2019\u201c\u201d\u2026\u00b7]+$')
IMAGE_RE = re.compile(r"^!\[([^\]]*)\]\(([^)]+)\)\s*$")
HEADING_RE = re.compile(r"^(#{1,2})[ \t]+(.*)$")
LIST_RE = re.compile(r"^([-*+]|\d+[.)、])\s+")


def validate_plain_line(text: str, line: int) -> None:
    if not text:
        return
    if "$" in text:
        raise RenderFailure("parse", "inline math is not supported; use a standalone $$ block", line)
    if "\\" in text:
        raise RenderFailure("parse", "backslash/LaTeX commands are only allowed inside $$ math", line)
    if not ALLOWED_PLAIN.fullmatch(text):
        bad = next((c for c in text if not ALLOWED_PLAIN.fullmatch(c)), "?")
        raise RenderFailure("parse", f"unsupported Markdown/character {bad!r} in plain text", line)


def _check_no_links(path: Path, input_dir: Path, line: int) -> None:
    current = path
    try:
        resolved = path.resolve(strict=True)
    except FileNotFoundError as error:
        raise RenderFailure("parse", f"image file not found: {path}", line) from error
    if not resolved.is_relative_to(input_dir.resolve()):
        raise RenderFailure("parse", f"image path escapes the input directory: {path}", line)
    cursor = resolved
    while True:
        if cursor.is_symlink() or getattr(cursor, "is_junction", lambda: False)():
            raise RenderFailure("parse", f"image path contains a link/junction: {cursor}", line)
        if cursor == cursor.parent:
            break
        cursor = cursor.parent
    if not resolved.is_file() or resolved.suffix.lower() != ".png":
        raise RenderFailure("parse", f"image must be a regular .png file: {path}", line)
    try:
        from PIL import Image
        with Image.open(resolved) as image:
            if image.format != "PNG":
                raise RenderFailure("parse", f"image is not a PNG container: {path}", line)
            width, height = image.size
    except RenderFailure:
        raise
    except Exception as error:
        raise RenderFailure("parse", f"cannot decode PNG image {path}: {type(error).__name__}", line) from error
    return resolved, width, height


# Curated TeX subset.  No raw TeX execution, file IO, definitions or packages.
TEX_COMMANDS = {
    "frac", "dfrac", "tfrac", "cfrac", "sqrt", "int", "iint", "iiint", "oint",
    "sum", "prod", "coprod", "lim", "limsup", "liminf", "sup", "inf", "min", "max",
    "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan",
    "sinh", "cosh", "tanh", "log", "ln", "lg", "exp", "det", "dim", "ker", "deg",
    "gcd", "Pr", "operatorname", "bmod", "pmod",
    "alpha", "beta", "gamma", "delta", "epsilon", "varepsilon", "zeta", "eta",
    "theta", "vartheta", "iota", "kappa", "lambda", "mu", "nu", "xi", "pi",
    "varpi", "rho", "varrho", "sigma", "varsigma", "tau", "upsilon", "phi",
    "varphi", "chi", "psi", "omega", "Gamma", "Delta", "Theta", "Lambda", "Xi",
    "Pi", "Sigma", "Upsilon", "Phi", "Psi", "Omega",
    "pm", "mp", "times", "div", "cdot", "ast", "star", "circ", "bullet",
    "le", "leq", "ge", "geq", "lt", "gt", "ne", "neq", "approx", "sim", "simeq",
    "equiv", "propto", "parallel", "perp", "mid", "nmid", "in", "notin",
    "subset", "supset", "subseteq", "supseteq", "cup", "cap", "forall", "exists",
    "neg", "land", "lor", "emptyset", "varnothing", "infty", "partial", "nabla",
    "to", "rightarrow", "leftarrow", "leftrightarrow", "Rightarrow", "Leftarrow",
    "Leftrightarrow", "uparrow", "downarrow", "because", "therefore",
    "cdots", "ldots", "dots", "vdots", "ddots", "angle", "square", "triangle",
    "left", "right", "big", "Big", "bigg", "Bigg", "bigl", "bigr", "Bigl", "Bigr",
    "biggl", "biggr", "Biggl", "Biggr", "langle", "rangle", "lvert", "rvert",
    "lVert", "rVert", "vert", "Vert", "lfloor", "rfloor", "lceil", "rceil",
    "lbrace", "rbrace", "lbrack", "rbrack", "backslash",
    "mathrm", "mathbf", "mathit", "mathsf", "mathtt", "mathnormal", "text",
    "textbf", "textit", "textrm", "mbox", "hbox", "overline", "underline",
    "hat", "widehat", "tilde", "widetilde", "bar", "vec", "dot", "ddot",
    "dddot", "acute", "grave", "breve", "check", "mathring", "overset",
    "underset", "stackrel", "substack", "binom", "dbinom", "tbinom", "choose",
    "not", "cancel", "bcancel", "xcancel", "phantom", "hphantom", "vphantom",
    "displaystyle", "textstyle", "scriptstyle", "scriptscriptstyle", "limits",
    "nolimits", "quad", "qquad", "enspace", "thinspace", "negthinspace",
    "begin", "end",
}
ALLOWED_ENVS = {
    "pmatrix", "bmatrix", "Bmatrix", "vmatrix", "Vmatrix", "matrix",
    "smallmatrix", "cases", "aligned", "align", "align*", "array", "split",
    "gathered",
}


def validate_formula(latex: str, line: int) -> None:
    if not latex.strip():
        raise RenderFailure("parse", "empty display formula", line)
    if "$$" in latex:
        raise RenderFailure("parse", "unexpected $$ inside formula", line)
    depth = 0
    env_stack: list[str] = []
    i = 0
    while i < len(latex):
        c = latex[i]
        if c == "\\":
            if i + 1 >= len(latex):
                raise RenderFailure("parse", "formula ends with a lone backslash", line)
            nxt = latex[i + 1]
            if nxt == "\\":
                i += 2
                continue
            if nxt in ",:;! ":
                i += 2
                continue
            if nxt.isalpha():
                j = i + 1
                while j < len(latex) and latex[j].isalpha():
                    j += 1
                command = latex[i + 1:j]
                if command in {"begin", "end"}:
                    match = re.match(r"\s*\{([A-Za-z*]+)\}", latex[j:])
                    if not match:
                        raise RenderFailure("parse", f"\\{command} needs an environment name", line)
                    env = match.group(1)
                    if env not in ALLOWED_ENVS:
                        raise RenderFailure("parse", f"unsupported environment: {env}", line)
                    if command == "begin":
                        env_stack.append(env)
                    else:
                        if not env_stack or env_stack[-1] != env:
                            raise RenderFailure("parse", f"mismatched \\end{{{env}}}", line)
                        env_stack.pop()
                    i = j + match.end()
                    continue
                if command not in TEX_COMMANDS:
                    raise RenderFailure("parse", f"unsupported TeX command: \\{command}", line)
                i = j
                continue
            if nxt in "&%$#_{}":
                i += 2
                continue
            raise RenderFailure("parse", f"unsupported TeX escape: \\{nxt}", line)
        if c == "{":
            depth += 1
        elif c == "}":
            depth -= 1
            if depth < 0:
                raise RenderFailure("parse", "unbalanced closing brace in formula", line)
        elif c == "$":
            raise RenderFailure("parse", "unexpected $ inside formula", line)
        elif c == "%":
            raise RenderFailure("parse", "raw TeX comments are not supported in formulas", line)
        i += 1
    if depth != 0:
        raise RenderFailure("parse", "unbalanced braces in formula", line)
    if env_stack:
        raise RenderFailure("parse", f"unclosed environment: {env_stack[-1]}", line)


def parse_document(path: Path) -> Document:
    raw = path.read_bytes()
    try:
        text = raw.decode("utf-8-sig")
    except UnicodeDecodeError as error:
        prefix = raw[:error.start].decode("utf-8", "ignore")
        raise RenderFailure("parse", "input is not valid UTF-8", prefix.count("\n") + 1) from error
    input_dir = path.resolve().parent
    raw_lines = text.splitlines()
    records: list[dict[str, Any]] = []
    i = 0
    all_formula_lines: list[int] = []
    char_first_line: dict[str, int] = {}
    han_count = 0
    image_records: list[dict] = []
    while i < len(raw_lines):
        line_no = i + 1
        raw_line = raw_lines[i]
        stripped = raw_line.strip()
        if stripped.startswith("$$"):
            if stripped == "$$":
                open_line = line_no
                parts: list[str] = []
                i += 1
                while i < len(raw_lines) and raw_lines[i].strip() != "$$":
                    parts.append(raw_lines[i])
                    i += 1
                if i >= len(raw_lines):
                    raise RenderFailure("parse", "unclosed $$ display formula", open_line)
                latex = "\n".join(parts).strip()
                close_line = i + 1
                validate_formula(latex, open_line)
                records.append({
                    "kind": "formula", "start_line": open_line, "end_line": close_line,
                    "raw_lines": raw_lines[open_line - 1:close_line], "formula_line": open_line,
                })
                all_formula_lines.append(open_line)
                i += 1
                continue
            if stripped.endswith("$$") and len(stripped) >= 4 and stripped.count("$$") == 2:
                latex = stripped[2:-2].strip()
                validate_formula(latex, line_no)
                records.append({
                    "kind": "formula", "start_line": line_no, "end_line": line_no,
                    "raw_lines": [raw_line.strip()], "formula_line": line_no,
                })
                all_formula_lines.append(line_no)
                i += 1
                continue
            raise RenderFailure("parse", "display formula must use standalone $$ delimiters", line_no)
        if not stripped:
            records.append({"kind": "blank", "start_line": line_no, "end_line": line_no,
                            "raw_lines": [""]})
            i += 1
            continue
        if stripped.startswith("#"):
            match = HEADING_RE.fullmatch(stripped)
            if not match:
                raise RenderFailure("parse", "only '# ' and '## ' headings are supported", line_no)
            level = len(match.group(1))
            heading = match.group(2).strip()
            validate_plain_line(heading, line_no)
            if not heading:
                raise RenderFailure("parse", "empty heading", line_no)
            for char in heading:
                if is_cjk(char):
                    han_count += 1
                    char_first_line.setdefault(char, line_no)
            records.append({"kind": "heading", "level": level, "text": heading,
                            "start_line": line_no, "end_line": line_no,
                            "raw_lines": [raw_line.strip()]})
            i += 1
            continue
        image_match = IMAGE_RE.fullmatch(stripped)
        if image_match:
            alt, target = image_match.group(1), image_match.group(2).strip()
            validate_plain_line(alt, line_no)
            if target.startswith(("http:", "https:", "//", "file:")) or "://" in target:
                raise RenderFailure("parse", "network image links are not allowed", line_no)
            target = target.replace("\\", "/")
            if target.startswith("/") or re.match(r"^[A-Za-z]:", target) or ".." in target.split("/"):
                raise RenderFailure("parse", "image path must be a relative path inside the input directory", line_no)
            resolved, width, height = _check_no_links(
                input_dir.joinpath(target), input_dir, line_no)
            image_sha = sha256_file(resolved)
            rec = {
                "line": line_no, "alt": alt, "target": target, "resolved": str(resolved),
                "sha256": image_sha, "width": width, "height": height,
            }
            image_records.append(rec)
            records.append({
                "kind": "image", "start_line": line_no, "end_line": line_no,
                "raw_lines": [f"![{alt}]({target})"], "image": rec,
            })
            i += 1
            continue
        if LIST_RE.match(stripped) or stripped.startswith((">", "|", "```", "~~~", "---")):
            raise RenderFailure("parse", "unsupported Markdown block (lists/tables/quotes/code/rule)", line_no)
        validate_plain_line(stripped, line_no)
        for char in stripped:
            if is_cjk(char):
                han_count += 1
                char_first_line.setdefault(char, line_no)
        records.append({"kind": "text", "text": stripped, "start_line": line_no,
                        "end_line": line_no, "raw_lines": [stripped]})
        i += 1

    nonblank = [rec for rec in records if rec["kind"] != "blank"]
    if not nonblank:
        raise RenderFailure("parse", "input contains no supported content")
    if nonblank[0]["kind"] != "heading" or nonblank[0]["level"] != 1:
        raise RenderFailure("parse", "the first content block must be an H1 heading", nonblank[0]["start_line"])

    sections: list[Section] = []
    current: list[dict] = []
    section_index = 0
    for rec in records:
        if rec["kind"] == "heading" and rec["level"] == 2 and any(
                item["kind"] != "blank" for item in current):
            section_index += 1
            sections.append(_make_section(section_index, current))
            current = []
        current.append(rec)
    if any(item["kind"] != "blank" for item in current):
        section_index += 1
        sections.append(_make_section(section_index, current))
    elif not sections:
        raise RenderFailure("parse", "no non-empty section was found")
    if not sections:
        raise RenderFailure("parse", "no non-empty section was found")
    if any(not section.lines for section in sections):
        raise RenderFailure("parse", "empty section detected after H2 split")
    return Document(
        raw=raw, raw_sha256=sha256_bytes(raw), source_path=path.resolve(),
        sections=sections, han_count=han_count, formula_count=len(all_formula_lines),
        image_count=len(image_records), char_first_line=char_first_line,
        formula_line_numbers=all_formula_lines,
        unique_han=len({c for c in char_first_line}),
    )


def _make_section(index: int, records: list[dict]) -> Section:
    lines: list[str] = []
    image_records: list[dict] = []
    formula_lines: list[int] = []
    first_content = None
    last_content = None
    for rec in records:
        lines.extend(rec["raw_lines"])
        if rec["kind"] != "blank" and first_content is None:
            first_content = rec["start_line"]
        if rec["kind"] != "blank":
            last_content = rec["end_line"]
        if rec["kind"] == "image":
            image_records.append(rec["image"])
        if rec["kind"] == "formula":
            formula_lines.append(rec["formula_line"])
    return Section(
        index=index, start_line=first_content or 1, end_line=last_content or (first_content or 1),
        lines=lines, formula_lines=formula_lines, image_records=image_records)


# ---------------------------------------------------------------- runtime/env

def runtime_paths(runtime: Path) -> dict[str, Path]:
    return {
        "runtime": runtime,
        "source": runtime / "source" / "holograph",
        "tex": runtime / "tex",
        "texbin": runtime / "tex" / "TinyTeX" / "bin" / "windows",
        "texhome": runtime / "tex" / "texhome",
        "texmf_config": runtime / "tex" / "texmf-config",
        "texmf_var": runtime / "tex" / "texmf-var",
        "texmf_cache": runtime / "tex" / "texmf-cache",
    }


def validate_runtime(paths: dict[str, Path], style_config: dict) -> None:
    for key in ("source", "tex", "texbin", "texhome", "texmf_config", "texmf_var", "texmf_cache"):
        if not paths[key].exists():
            raise RenderFailure("preflight", f"runtime path missing: {key}={paths[key]}")
    pyproject = paths["source"] / "pyproject.toml"
    if not pyproject.is_file():
        raise RenderFailure("preflight", "runtime Holograph pyproject.toml is missing")
    version_match = re.search(r'^version\s*=\s*"([^"]+)"', pyproject.read_text(encoding="utf-8"), re.M)
    expected = style_config["engine"].get("version")
    if version_match and expected and version_match.group(1) != expected:
        raise RenderFailure("preflight", f"Holograph version {version_match.group(1)} != style config {expected}")
    for code, style in style_config["styles"].items():
        preset_dir = paths["source"] / "data" / "p3" / ("preset_" + style["preset"])
        if not preset_dir.is_dir():
            raise RenderFailure("preflight", f"preset directory for style {code} is missing: {preset_dir}")


def build_child_env(paths: dict[str, Path], work_env: Path) -> dict[str, str]:
    system_root = os.environ.get("SystemRoot", r"C:\Windows")
    system32 = os.path.join(system_root, "System32")
    home = work_env / "home"
    tmp = work_env / "tmp"
    env = {
        "SystemRoot": system_root, "WINDIR": system_root,
        "COMSPEC": os.environ.get("COMSPEC", os.path.join(system32, "cmd.exe")),
        "PATHEXT": os.environ.get("PATHEXT", ".COM;.EXE;.BAT;.CMD"),
        "OS": "Windows_NT",
        "PATH": ";".join([str(paths["texbin"]), system32, system_root]),
        "HOME": str(home), "USERPROFILE": str(home),
        "APPDATA": str(home / "AppData" / "Roaming"),
        "LOCALAPPDATA": str(home / "AppData" / "Local"),
        "TEMP": str(tmp), "TMP": str(tmp), "TMPDIR": str(tmp),
        "MPLCONFIGDIR": str(work_env / "mpl"), "MPLBACKEND": "Agg",
        "XDG_CACHE_HOME": str(work_env / "xdg" / "cache"),
        "XDG_CONFIG_HOME": str(work_env / "xdg" / "config"),
        "XDG_DATA_HOME": str(work_env / "xdg" / "data"),
        "PYTHONDONTWRITEBYTECODE": "1", "PYTHONNOUSERSITE": "1",
        "PYTHONUTF8": "1", "PYTHONIOENCODING": "utf-8",
        "PYTHONPYCACHEPREFIX": str(work_env / "python-cache"),
        "PYTHONUSERBASE": str(work_env / "python-userbase"),
        "PYTHONPATH": str(paths["source"]),
        "HOLOGRAPH_HOME": str(paths["source"]),
        "FN_TEXBIN": str(paths["texbin"]),
        "TEXMFHOME": str(paths["texhome"]),
        "TEXMFCONFIG": str(paths["texmf_config"]),
        "TEXMFVAR": str(paths["texmf_var"]),
        "TEXMFCACHE": str(paths["texmf_cache"]),
        "HF_HUB_OFFLINE": "1", "TRANSFORMERS_OFFLINE": "1", "HF_DATASETS_OFFLINE": "1",
        "PIP_NO_INDEX": "1", "PIP_DISABLE_PIP_VERSION_CHECK": "1", "DO_NOT_TRACK": "1",
    }
    pandoc = Path(sys.executable).resolve().parent.parent / "Lib" / "site-packages" / "pypandoc" / "files" / "pandoc.exe"
    if not pandoc.is_file():
        raise RenderFailure("preflight", f"pandoc not found beside the chosen Python: {pandoc}")
    env["FN_PANDOC"] = str(pandoc)
    for key in ("HOME", "USERPROFILE", "APPDATA", "LOCALAPPDATA", "TEMP", "TMP", "TMPDIR",
                "MPLCONFIGDIR", "XDG_CACHE_HOME", "XDG_CONFIG_HOME", "XDG_DATA_HOME",
                "PYTHONPYCACHEPREFIX", "PYTHONUSERBASE"):
        Path(env[key]).mkdir(parents=True, exist_ok=True)
    return env


def asset_digest(source: Path, preset: str) -> str:
    digest = hashlib.sha256()
    digest.update(UPSTREAM_COMMIT.encode("ascii"))
    files: list[Path] = [source / "pyproject.toml"]
    for dirname in ("holograph", "p1", "p2", "p3", "p6", "p9"):
        root = source / dirname
        if root.is_dir():
            files.extend(sorted(root.rglob("*.py")))
    preset_dir = source / "data" / "p3" / ("preset_" + preset)
    if not preset_dir.is_dir():
        raise RenderFailure("preflight", f"preset directory missing: {preset_dir}")
    files.extend(sorted(path for path in preset_dir.rglob("*") if path.is_file()))
    for path in files:
        if not path.is_file():
            continue
        digest.update(path.relative_to(source).as_posix().encode("utf-8"))
        digest.update(b"\0")
        digest.update(sha256_file(path).encode("ascii"))
        digest.update(b"\0")
    return digest.hexdigest().upper()


# ---------------------------------------------------------------- cache

def valid_section_pdf(data: bytes) -> bool:
    try:
        import fitz
        with fitz.open(stream=data, filetype="pdf") as document:
            if document.page_count < 1:
                return False
            for page in document:
                if abs(page.rect.width - TARGET_PDF_PT[0]) > 0.01 or abs(page.rect.height - TARGET_PDF_PT[1]) > 0.01:
                    return False
        return True
    except Exception:
        return False


class SectionCache:
    """Use D's frozen byte cache when tools/handwriting/cache/store.py exists.

    Current value is a section-level normalized PDF (not transparent block
    bytes); top-level cacheHits/cacheMisses count section lookups.
    """

    def __init__(self, root: Path | None):
        self.root = Path(root).resolve() if root is not None else None
        self.backend = "none"
        self._d = None
        self._local_dir: Path | None = None
        if self.root is None:
            return
        tools_root = ROOT / "tools" / "handwriting"
        store_file = tools_root / "cache" / "store.py"
        if store_file.is_file():
            if str(tools_root) not in sys.path:
                sys.path.insert(0, str(tools_root))
            try:
                from cache.store import Cache
                self._d = Cache(str(self.root))
            except Exception as error:
                raise RenderFailure("preflight", f"cannot initialize D cache.store.Cache: {type(error).__name__}: {error}") from error
            self.backend = "D cache.store.Cache (quietcampus-cache/1)"
        else:
            self._local_dir = self.root / CACHE_SUBDIR
            self._local_dir.mkdir(parents=True, exist_ok=True)
            self.backend = "engine-local-section-pdf"

    @staticmethod
    def _digest(key: dict) -> str:
        canonical = json.dumps(key, ensure_ascii=False, sort_keys=True, separators=(",", ":")).encode("utf-8")
        return sha256_bytes(canonical)

    def get(self, key: dict) -> tuple[bytes | None, str | None]:
        if self.root is None:
            return None, None
        if self._d is not None:
            try:
                data = self._d.get(key)
            except Exception as error:
                raise RenderFailure("cache", f"D cache get failed: {type(error).__name__}: {error}") from error
            if data is None or not valid_section_pdf(data):
                return None, None
            digest = self._digest(key)
            try:
                if hasattr(self._d, "key_digest"):
                    digest = self._d.key_digest(key)
            except Exception:
                pass
            return data, str(digest)
        path = self._local_dir / (self._digest(key) + ".pdf") if self._local_dir is not None else None
        if path is None or not path.is_file():
            return None, None
        try:
            data = path.read_bytes()
            if not valid_section_pdf(data):
                return None, None
            return data, display_path(path)
        except Exception:
            return None, None

    def put(self, key: dict, data: bytes) -> str | None:
        if self.root is None:
            return None
        if self._d is not None:
            try:
                self._d.put(key, data)
            except Exception as error:
                raise RenderFailure("cache", f"D cache put failed: {type(error).__name__}: {error}") from error
            digest = self._digest(key)
            try:
                if hasattr(self._d, "key_digest"):
                    digest = self._d.key_digest(key)
            except Exception:
                pass
            return str(digest)
        path = self._local_dir / (self._digest(key) + ".pdf") if self._local_dir is not None else None
        if path is None:
            return None
        tmp = path.with_name(path.name + ".tmp-" + hashlib.sha256(os.urandom(8)).hexdigest()[:12])
        with tmp.open("wb") as stream:
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(tmp, path)
        return display_path(path)

    def describe(self, hits: int, misses: int) -> dict:
        return {
            "kind": "section-normalized-pdf",
            "backend": self.backend,
            "directory": display_path(self.root) if self.root else None,
            "hits": hits, "misses": misses,
            "unit": "section normalized PDF bytes (not transparent glyph/block PNG bytes)",
            "note": "D Cache is used when tools/handwriting/cache/store.py is present; stable key includes renderer/styles digests, style/preset asset digest, seed, section position, content/image digests and page parameters",
        }


# ---------------------------------------------------------------- Holograph

def analyze_holograph_log(text: str, doc: Document, section: Section) -> tuple[list[dict], str | None]:
    """Return (fallback records, fatal first message)."""
    fallbacks: list[dict] = []
    fatal: str | None = None
    for raw_line in text.splitlines():
        line = raw_line.strip()
        if not line:
            continue
        if "SyntaxWarning" in line or "DeprecationWarning" in line:
            continue
        if line.startswith("TeX error:"):
            fatal = fatal or line
        elif line.startswith("TeX could not set a formula, using mathtext:") or \
                line.startswith("mathtext cannot either, formula left out:") or \
                line.startswith("cannot write:") or line.startswith("no handwriting for "):
            fatal = fatal or line
        elif line.startswith("picture not found:"):
            fatal = fatal or line
        elif "they are left out:" in line or "borrowed from another preset:" in line or \
                "借用了另一套预设" in line or "先跳过：" in line or "哪套字迹里都没有" in line:
            fatal = fatal or line
        elif line.startswith("warning:"):
            fallbacks.append({"line": section.start_line, "reason": line})
    if fatal:
        missing_chars = []
        for token in ("cannot write:", "先跳过：", "they are left out:"):
            if token in fatal:
                tail = fatal.split(token, 1)[1]
                missing_chars.extend(c for c in tail if is_cjk(c))
        if missing_chars:
            line = min((doc.char_first_line.get(c, section.start_line) for c in missing_chars), default=section.start_line)
        elif section.formula_lines:
            line = section.formula_lines[0]
        else:
            line = section.start_line
        return fallbacks, f"line {line}: {fatal}"
    return fallbacks, None


def build_holograph_command(
    style_config: dict, style: str, section_md: Path, out_prefix: Path, seed: int,
) -> list[str]:
    style = style_config["styles"][style]
    render = style_config["engine"]
    return [
        sys.executable, "-B", "-m", "holograph", "render", str(section_md),
        "--hand", "preset:" + style["preset"],
        "--paper", render["paper"],
        "--look", *render["looks"],
        "--seed", str(seed),
        "--out", str(out_prefix),
    ]


def crop_and_ink_check(page, required_clear_margin: float) -> tuple[Any, dict]:
    import fitz
    rect = page.rect
    wanted_h = rect.width * 4.0 / 3.0
    if rect.height <= wanted_h + 0.5:
        raise RenderFailure("normalize", f"native page is not tall enough for 3:4 crop: {rect}")
    margin = (rect.height - wanted_h) / 2.0
    clip = fitz.Rect(rect.x0, rect.y0 + margin, rect.x1, rect.y1 - margin)
    pix = page.get_pixmap(dpi=120, colorspace=fitz.csGRAY, alpha=False)
    try:
        from PIL import Image
        image = Image.frombytes("L", (pix.width, pix.height), pix.samples)
        mask = image.point(lambda value: 255 if value < INK_THRESHOLD else 0)
        bbox = mask.getbbox()
    finally:
        pix = None
    if bbox is None:
        raise RenderFailure("normalize", "native page has no dark ink (refusing to emit a blank page)")
    margin_px = margin / 72.0 * 120.0
    if bbox[1] < margin_px - 1 or bbox[3] > (image.height - margin_px) + 1:
        raise RenderFailure(
            "normalize",
            f"3:4 center crop would cut dark ink: bbox={bbox}, margin_px={margin_px:.2f}")
    return clip, {
        "sourceRectPt": [round(rect.width, 3), round(rect.height, 3)],
        "clipPt": [round(clip.x0, 4), round(clip.y0, 4), round(clip.x1, 4), round(clip.y1, 4)],
        "inkBBoxPx120": list(bbox), "marginPx120": round(margin_px, 3),
    }


def normalize_native_pdf(native_pdf: Path) -> tuple[bytes, list[dict], int]:
    import fitz
    try:
        source = fitz.open(str(native_pdf))
    except Exception as error:
        raise RenderFailure("normalize", f"cannot open Holograph PDF: {type(error).__name__}: {error}") from error
    out = fitz.open()
    records = []
    try:
        if source.page_count < 1:
            raise RenderFailure("normalize", "Holograph produced no pages")
        for pno in range(source.page_count):
            page = source[pno]
            clip, record = crop_and_ink_check(page, 0)
            newpage = out.new_page(width=TARGET_PDF_PT[0], height=TARGET_PDF_PT[1])
            newpage.show_pdf_page(fitz.Rect(0, 0, TARGET_PDF_PT[0], TARGET_PDF_PT[1]),
                                  source, pno, clip=clip, keep_proportion=True)
            records.append({"sourcePage": pno + 1, **record})
        data = out.tobytes(garbage=3, deflate=True)
        count = out.page_count
    finally:
        out.close()
        source.close()
    return data, records, count


def render_section(
    style_config: dict, style: str, seed: int, section: Section, doc: Document,
    work_section_dir: Path, work_native_dir: Path, paths: dict[str, Path], env: dict[str, str],
) -> tuple[bytes, list[dict], str]:
    section_md = work_section_dir / f"section-{section.index:02d}.md"
    section_md.write_bytes(section.markdown())
    for image in section.image_records:
        target = work_section_dir / image["target"]
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(image["resolved"], target)
    out_prefix = work_native_dir / f"section-{section.index:02d}" / f"section-{section.index:02d}"
    out_prefix.parent.mkdir(parents=True, exist_ok=True)
    command = build_holograph_command(style_config, style, section_md, out_prefix, seed)
    started = time.perf_counter()
    try:
        process = subprocess.run(
            command, cwd=str(work_section_dir), env=env, capture_output=True, text=True,
            encoding="utf-8", errors="replace", timeout=900,
        )
    except subprocess.TimeoutExpired as error:
        raise RenderFailure("render", f"Holograph timed out after {error.timeout}s", section.start_line) from error
    elapsed = round(time.perf_counter() - started, 3)
    log = (process.stdout or "") + ("\n" + process.stderr if process.stderr else "")
    fallbacks, fatal = analyze_holograph_log(log, doc, section)
    if process.returncode != 0:
        tail = log.strip()[-900:]
        raise RenderFailure(
            "render", f"Holograph exited {process.returncode}: {tail}", section.start_line)
    if fatal:
        line = section.start_line
        match = re.match(r"line (\d+):", fatal)
        if match:
            line = int(match.group(1))
        raise RenderFailure("render", fatal.split(": ", 1)[-1], line)
    native_pdf = out_prefix.with_suffix(".pdf")
    if not native_pdf.is_file():
        raise RenderFailure("render", f"Holograph did not write PDF: {native_pdf}", section.start_line)
    data, page_records, page_count = normalize_native_pdf(native_pdf)
    return data, page_records, f"section-{section.index:02d} took {elapsed}s"


# ---------------------------------------------------------------- main

def main() -> int:
    internal_start = time.perf_counter()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--seed", type=int, default=0)
    parser.add_argument("--style", default=None)
    parser.add_argument("--cache", type=Path)
    parser.add_argument("--runtime", type=Path,
                        default=Path(os.environ.get("QC_HOLOGRAPH_RUNTIME", str(DEFAULT_RUNTIME))))
    args = parser.parse_args()
    input_path = args.input.resolve()
    out = args.out.resolve()
    if out.exists():
        print(f"ERROR stage=preflight: output already exists: {out}", file=sys.stderr)
        return 2
    if not input_path.is_file():
        print(f"ERROR stage=preflight: input not found: {input_path}", file=sys.stderr)
        return 2
    created_out = False
    try:
        style_config, style_config_sha = load_style_config()
        renderer_sha = sha256_file(Path(__file__).resolve())
        style = args.style or style_config["default"]
        if style not in style_config["styles"]:
            raise RenderFailure("preflight", f"unsupported style {style!r}; allowed A/C/E")
        style_info = style_config["styles"][style]
        paths = runtime_paths(args.runtime.resolve())
        validate_runtime(paths, style_config)
        doc = parse_document(input_path)
        out.mkdir(parents=True, exist_ok=False)
        created_out = True
        work = out / "_work"
        work_sections = work / "sections"
        work_native = work / "native"
        work_env = work / "env"
        work_sections.mkdir(parents=True, exist_ok=True)
        work_native.mkdir(parents=True, exist_ok=True)
        work_env.mkdir(parents=True, exist_ok=True)
        env = build_child_env(paths, work_env)
        cache = SectionCache(args.cache)
        cache_hits = 0
        cache_misses = 0
        cache_entries = []
        digest = asset_digest(paths["source"], style_info["preset"])
        section_results: list[bytes] = []
        section_records = []
        fallbacks: list[dict] = []
        render_started = time.perf_counter()
        for section in doc.sections:
            image_digests = [{"target": image["target"], "sha256": image["sha256"],
                              "width": image["width"], "height": image["height"]}
                             for image in section.image_records]
            cache_key = {
                "schema": CACHE_SCHEMA,
                "version": 1,
                "engine": "holograph",
                "engineVersion": style_config["engine"]["version"],
                "upstreamCommit": UPSTREAM_COMMIT,
                "style": style,
                "preset": style_info["preset"],
                "assetDigest": digest,
                "rendererSha256": renderer_sha,
                "styleConfigSha256": style_config_sha,
                "seed": args.seed,
                "position": section.index,
                "contentSha256": sha256_bytes(section.markdown()),
                "imageDigests": image_digests,
                "width": TARGET_PNG[0], "height": TARGET_PNG[1],
                "pdfSizePt": list(TARGET_PDF_PT), "dpi": TARGET_DPI,
                "params": {
                    "paper": style_config["engine"]["paper"],
                    "looks": style_config["engine"]["looks"],
                    "mathEngine": style_config["engine"]["mathEngine"],
                    "normalization": style_config["page"]["normalization"],
                    "upstreamCommit": UPSTREAM_COMMIT,
                },
            }
            cached, cache_path = cache.get(cache_key)
            if cached is not None:
                cache_hits += 1
                cache_flag = "hit"
                page_records = []
                page_count = None
                import fitz
                with fitz.open(stream=cached, filetype="pdf") as document:
                    page_count = document.page_count
                section_pdf = cached
                section_note = "reused"
            else:
                cache_misses += 1
                cache_flag = "miss"
                section_pdf, page_records, section_note = render_section(
                    style_config, style, args.seed, section, doc, work_sections, work_native, paths, env)
                page_count = len(page_records)
                cache_put_path = cache.put(cache_key, section_pdf)
                cache_path = cache_put_path
            section_results.append(section_pdf)
            section_records.append({
                "index": section.index, "startLine": section.start_line, "endLine": section.end_line,
                "cache": cache_flag, "cacheEntry": cache_path, "cacheBackend": cache.backend,
                "pageCount": page_count, "imageCount": len(section.image_records),
                "formulaLines": section.formula_lines,
                "pages": page_records,
                "note": section_note,
            })
        render_seconds = round(time.perf_counter() - render_started, 3)

        import fitz
        final_pdf = fitz.open()
        try:
            for index, section_pdf in enumerate(section_results, start=1):
                with fitz.open(stream=section_pdf, filetype="pdf") as source:
                    if source.page_count < 1:
                        raise RenderFailure("normalize", f"section {index} has no pages")
                    final_pdf.insert_pdf(source)
            pdf_path = out / "document.pdf"
            final_pdf.save(str(pdf_path), garbage=3, deflate=True)
            page_count = final_pdf.page_count
        finally:
            final_pdf.close()

        page_files = []
        page_details = []
        with fitz.open(str(pdf_path)) as document:
            for index, page in enumerate(document, start=1):
                pix = page.get_pixmap(dpi=TARGET_DPI, alpha=False)
                if (pix.width, pix.height) != TARGET_PNG:
                    raise RenderFailure("normalize", f"page {index} raster is {pix.width}x{pix.height}, expected {TARGET_PNG}")
                file = out / f"page-{index}.png"
                pix.save(str(file))
                page_files.append(file.name)
                page_details.append({
                    "page": index, "file": file.name, "width": pix.width, "height": pix.height,
                    "sha256": sha256_file(file), "bytes": file.stat().st_size,
                })
        # Work material is temporary; remove it after all outputs are safely written.
        shutil.rmtree(work, ignore_errors=True)
        for leftover in (out / "_work",):
            if leftover.exists():
                shutil.rmtree(leftover, ignore_errors=True)
        internal_seconds = round(time.perf_counter() - internal_start, 3)
        full_seconds = process_elapsed_seconds()
        wall_seconds = full_seconds if full_seconds is not None else internal_seconds
        manifest = {
            "engine": f"Holograph {style_config['engine']['version']} native (XeLaTeX math; {style_config['engine']['paper']})",
            "style": style,
            "seed": args.seed,
            "inputSha256": doc.raw_sha256,
            "pages": page_files,
            "hanCount": doc.han_count,
            "formulaCount": doc.formula_count,
            "imageCount": doc.image_count,
            "fallbacks": fallbacks,
            "cacheHits": cache_hits,
            "cacheMisses": cache_misses,
            "wallSeconds": wall_seconds,
            "schema": "quietcampus-handwriting-manifest-1",
            "engineVersion": style_config["engine"]["version"],
            "upstreamCommit": UPSTREAM_COMMIT,
            "mathEngine": style_config["engine"]["mathEngine"],
            "styleConfig": {
                "sha256": style_config_sha,
                "label": style_info["label"],
                "preset": style_info["preset"],
                "presetParent": style_info["presetParent"],
                "rule": style_info["rule"],
                "kind": style_info["kind"],
                "paper": style_config["engine"]["paper"],
                "looks": style_config["engine"]["looks"],
                "pen": style_config["engine"]["pen"],
            },
            "input": display_path(input_path),
            "output": display_path(out),
            "generatedAt": beijing_now(),
            "internalWallSeconds": internal_seconds,
            "timings": {"renderSeconds": render_seconds, "totalInternalSeconds": internal_seconds},
            "page": {"width": TARGET_PNG[0], "height": TARGET_PNG[1],
                     "pdfWidthPt": TARGET_PDF_PT[0], "pdfHeightPt": TARGET_PDF_PT[1],
                     "dpi": TARGET_DPI, "normalization": style_config["page"]["normalization"]},
            "pageDetails": page_details,
            "pdf": {"file": "document.pdf", "pages": page_count,
                    "widthPt": TARGET_PDF_PT[0], "heightPt": TARGET_PDF_PT[1],
                    "sha256": sha256_file(pdf_path), "bytes": pdf_path.stat().st_size},
            "sections": section_records,
            "cache": cache.describe(cache_hits, cache_misses),
            "runtime": {"source": display_path(paths["source"]), "tex": display_path(paths["tex"]),
                        "assetDigest": digest},
            "limitations": [
                "Holograph native full-page rendering is used; it owns internal line/math layout. E layout.document is not consumed by this version; D cache.store.Cache is consumed for section-level normalized PDF bytes, not transparent glyph/block PNG bytes.",
                "cacheHits/cacheMisses count section-cache lookups; they are not glyph, formula or line-block cache counts.",
                "Default seed is 0 (R17 FIXTURE); round-16 blind samples used seed 20261231, so exact random drafts differ while style presets and look are preserved.",
                "Only the R17 common Markdown subset is accepted; arbitrary TeX, raw HTML, inline math, lists/tables and unknown commands fail.",
            ],
        }
        (out / "manifest.json").write_text(
            json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        print(f"OK style={style} pages={len(page_files)} han={doc.han_count} formulas={doc.formula_count} "
              f"images={doc.image_count} cache={cache_hits}/{cache_misses} wallSeconds={wall_seconds} "
              f"output={display_path(out)}")
        return 0
    except RenderFailure as error:
        if created_out:
            shutil.rmtree(out, ignore_errors=True)
        suffix = f" line={error.line}" if error.line is not None else ""
        print(f"ERROR stage={error.stage}{suffix}: {error.message}", file=sys.stderr)
        return 2
    except Exception as error:
        if created_out:
            shutil.rmtree(out, ignore_errors=True)
        print(f"ERROR stage=internal: {type(error).__name__}: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
