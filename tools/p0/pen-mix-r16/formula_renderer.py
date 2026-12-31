"""Md2Handwriting formula rendering with content validation and matrix repair.

Only the retained local Md2Handwriting source and fonts are used.  The command
whitelist is derived from the renderer's own supported sets; commands such as
``\\left``/``\\right`` (silently dropped upstream) and unknown TeX commands are
rejected.  The sole export-layer structural repair is for a whole formula that
is one ``pmatrix`` environment, whose outer parentheses are missing upstream.
"""

from __future__ import annotations

import hashlib
import math
import re
import subprocess
import sys
from pathlib import Path

from PIL import Image, ImageChops, ImageDraw

sys.dont_write_bytecode = True

ROOT = Path(__file__).resolve().parents[3]
MD2_SOURCE = ROOT / "target-round13/E/run-001/source/Md2Handwriting"
MD2_DEPS = ROOT / "target-round13/E/run-001/pydeps"
CHINESE_FONT = MD2_SOURCE / "to" / "香蕉闻雪灵感体.otf"
BASE_SIZE = 96
FORMULA_PROFILE = {
    "label": "r16-balanced-structure",
    "formula_scale": 0.86,
    "formula_stroke_width": 1.6,
    "math_symbol_bold_strength": 0.0,
    "formula_opacity": 100.0,
    "render_scale": 1.0,
}
ALLOWED_ENVIRONMENTS = {"pmatrix", "cases"}
TEXT_WRAPPER_COMMANDS = {
    "frac", "dfrac", "tfrac", "sqrt", "begin", "end", "text", "mbox",
    "operatorname", "mathrm", "mathit", "mathbf", "mathsf", "mathnormal",
    "quad", "qquad",
}


class FormulaError(Exception):
    pass


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def display_path(path: Path) -> str:
    path = Path(path).resolve()
    return str(path.relative_to(ROOT)).replace("\\", "/") if path.is_relative_to(ROOT) else str(path)


class FormulaEngine:
    def __init__(self, seed: int):
        sys.dont_write_bytecode = True
        if str(MD2_DEPS) not in sys.path:
            sys.path.insert(0, str(MD2_DEPS))
        if str(MD2_SOURCE) not in sys.path:
            sys.path.insert(0, str(MD2_SOURCE))
        import handwriting_app as app

        self.app = app
        self.seed = int(seed)
        self.font_path = CHINESE_FONT.resolve()
        self.math_font = Path(app.default_math_font_path()).resolve()
        if not self.font_path.is_file() or not self.math_font.is_file():
            raise FormulaError("retained Md2Handwriting fonts are missing")
        self.resolver = app.FontResolver(self.font_path, self.math_font)
        self.settings = app.RenderSettings(
            seed=self.seed,
            render_scale=FORMULA_PROFILE["render_scale"],
            formula_scale=FORMULA_PROFILE["formula_scale"],
            formula_stroke_width=FORMULA_PROFILE["formula_stroke_width"],
            math_symbol_bold_strength=FORMULA_PROFILE["math_symbol_bold_strength"],
            formula_opacity=FORMULA_PROFILE["formula_opacity"],
        )
        supported = set(TEXT_WRAPPER_COMMANDS)
        for name in ("FORMULA_FUNCTIONS", "FORMULA_SYMBOLS", "FORMULA_OPERATOR_COMMANDS"):
            value = getattr(app, name, None)
            if isinstance(value, dict):
                supported.update(value.keys())
            elif value is not None:
                supported.update(value)
        self.allowed_commands = supported
        self.source_commit = self._source_commit()

    @staticmethod
    def _source_commit() -> str:
        try:
            result = subprocess.run(
                ["git", "-C", str(MD2_SOURCE), "rev-parse", "HEAD"],
                capture_output=True, text=True, encoding="utf-8", timeout=10,
            )
            if result.returncode == 0:
                return result.stdout.strip()
        except Exception:
            pass
        return "unknown"

    def validate(self, latex: str) -> dict:
        """Validate the LaTeX subset; return structural information."""
        if not latex.strip():
            raise FormulaError("empty formula")
        if "$$" in latex:
            raise FormulaError("unexpected $$ marker inside formula")
        braces = 0
        env_stack: list[str] = []
        pmatrix_count = 0
        cases_count = 0
        index = 0
        length = len(latex)
        while index < length:
            char = latex[index]
            if char == "\\":
                if index + 1 >= length:
                    raise FormulaError("formula ends with a lone backslash")
                nxt = latex[index + 1]
                if nxt == "\\":
                    index += 2
                    continue
                if nxt in ",:;! ":
                    index += 2
                    continue
                if nxt.isalpha():
                    end = index + 1
                    while end < length and latex[end].isalpha():
                        end += 1
                    command = latex[index + 1:end]
                    if command in {"begin", "end"}:
                        match = re.match(r"\s*\{([A-Za-z*]+)\}", latex[end:])
                        if not match:
                            raise FormulaError(f"\\{command} is not followed by an environment name")
                        environment = match.group(1)
                        if environment not in ALLOWED_ENVIRONMENTS:
                            raise FormulaError(f"unsupported environment: {environment}")
                        if command == "begin":
                            env_stack.append(environment)
                            if environment == "pmatrix":
                                pmatrix_count += 1
                            if environment == "cases":
                                cases_count += 1
                        else:
                            if not env_stack or env_stack[-1] != environment:
                                raise FormulaError(f"mismatched \\end{{{environment}}}")
                            env_stack.pop()
                        index = end + match.end()
                        continue
                    if command not in self.allowed_commands:
                        raise FormulaError(f"unsupported LaTeX command: \\{command}")
                    index = end
                    continue
                raise FormulaError(f"unsupported escape sequence: \\{nxt}")
            if char == "{":
                braces += 1
            elif char == "}":
                braces -= 1
                if braces < 0:
                    raise FormulaError("unbalanced closing brace in formula")
            elif char == "$":
                raise FormulaError("unexpected $ inside formula")
            index += 1
        if braces != 0:
            raise FormulaError("unbalanced braces in formula")
        if env_stack:
            raise FormulaError(f"unclosed environment: {env_stack[-1]}")
        if pmatrix_count:
            if pmatrix_count != 1:
                raise FormulaError("more than one pmatrix environment is not supported")
            if not re.fullmatch(r"\s*\\begin\{pmatrix\}.*\\end\{pmatrix\}\s*", latex, re.S):
                raise FormulaError(
                    "embedded pmatrix is not supported because export-layer parentheses apply "
                    "only to a standalone matrix formula")
        return {"pmatrix": pmatrix_count == 1, "cases": cases_count > 0}

    def render(self, latex: str) -> Image.Image:
        try:
            return self.app.render_formula_image(
                latex, BASE_SIZE, self.settings,
                self.font_path, self.resolver, self.math_font,
            )
        except Exception as error:
            raise FormulaError(f"Md2Handwriting render failed: {type(error).__name__}: {error}") from error

    def metadata(self) -> dict:
        profile = dict(FORMULA_PROFILE)
        profile["seed"] = self.seed
        return {
            "engine": "Md2Handwriting",
            "source": display_path(MD2_SOURCE),
            "sourceCommit": self.source_commit,
            "baseSize": BASE_SIZE,
            "profile": profile,
            "settings": {
                "formula_scale": self.settings.formula_scale,
                "formula_stroke_width": self.settings.formula_stroke_width,
                "math_symbol_bold_strength": self.settings.math_symbol_bold_strength,
                "formula_opacity": self.settings.formula_opacity,
                "formula_jitter_factor": self.settings.formula_jitter_factor,
                "formula_line_waviness": self.settings.formula_line_waviness,
                "formula_offset_x": self.settings.formula_offset_x,
                "formula_offset_y": self.settings.formula_offset_y,
            },
            "seed": self.seed,
            "font": {"path": display_path(self.font_path), "sha256": sha256_file(self.font_path)},
            "mathFont": {"path": display_path(self.math_font), "sha256": sha256_file(self.math_font)},
            "allowedCommands": sorted(self.allowed_commands),
            "allowedEnvironments": sorted(ALLOWED_ENVIRONMENTS),
            "explicitlyUnsupported": ["\\left", "\\right", "\\bigl", "\\bigr", "embedded pmatrix", "unknown commands"],
        }


def add_matrix_parentheses(source_image: Image.Image) -> tuple[Image.Image, dict]:
    """Draw tall outer parentheses for the upstream pmatrix omission."""
    source = source_image.convert("RGBA")
    alpha = source.getchannel("A")
    side_pad = 36
    top_pad = 10
    width = source.width + 2 * side_pad
    height = source.height + 2 * top_pad
    body = Image.new("L", (width, height), 0)
    body.paste(alpha, (side_pad, top_pad))
    supersample = 4
    big = Image.new("L", (width * supersample, height * supersample), 0)
    draw = ImageDraw.Draw(big)
    y_start = top_pad - 4
    y_end = top_pad + source.height + 4
    steps = 320
    for side in ("left", "right"):
        points = []
        for index in range(steps + 1):
            t = index / steps
            y = y_start + (y_end - y_start) * t
            bow = math.sin(math.pi * t) ** 0.75
            wobble = 0.55 * math.sin(t * 8.0 + (0.7 if side == "left" else 2.1))
            if side == "left":
                x_end = side_pad - 4
                x = x_end - (x_end - 8) * bow
            else:
                x_end = width - side_pad + 4
                x = x_end + (width - 8 - x_end) * bow
            points.append(((x + wobble) * supersample, y * supersample))
        for index in range(steps):
            t_mid = (index + 0.5) / steps
            final_width = 3.7 + 0.8 * math.sqrt(math.sin(math.pi * t_mid))
            stroke = max(2, int(round(final_width * supersample)))
            a, b = points[index], points[index + 1]
            draw.line([a, b], fill=255, width=stroke)
            radius = stroke / 2.0
            draw.ellipse([a[0] - radius, a[1] - radius, a[0] + radius, a[1] + radius], fill=255)
    bracket = big.resize((width, height), Image.Resampling.LANCZOS)
    combined = ImageChops.lighter(body, bracket)
    layer = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    layer.putalpha(combined)
    return layer, {
        "sourceSize": [source.width, source.height],
        "fixedSize": [width, height],
        "sidePad": side_pad,
        "topPad": top_pad,
        "strokeWidthPx": [3.7, 4.5],
        "note": "upstream pmatrix omits outer parentheses; exporter draws them",
    }
