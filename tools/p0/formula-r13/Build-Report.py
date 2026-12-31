"""Build the offline Round 13 E report from fixed inputs and local run outputs."""

import hashlib
import html
import json
from datetime import datetime, timedelta, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round13/E/run-001"
REPORT = RUN / "report"
ASSETS = REPORT / "assets"
FORMULAS = json.loads((ROOT / "tools/p0/formula-r13/inputs/unified-formulas.json").read_text(encoding="utf-8"))
MANIFEST = json.loads((REPORT / "assets-manifest.json").read_text(encoding="utf-8"))
HF_HEAD = json.loads((RUN / "outputs/hfmath-author-repro/meta.json").read_text(encoding="utf-8"))
HF_NPM = json.loads((RUN / "outputs/hfmath-author-repro-npm/meta.json").read_text(encoding="utf-8"))
HF_MAIN = json.loads((RUN / "outputs/hfmath/meta.json").read_text(encoding="utf-8"))
JAVA = json.loads((RUN / "outputs/java-baseline/meta.json").read_text(encoding="utf-8"))
STATUS = "READY"
GENERATED = datetime.now(timezone(timedelta(hours=8))).strftime("%Y-%m-%d %H:%M +08:00")


def esc(value):
    return html.escape(str(value), quote=True)


def digest(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest().upper()


def zoom_img(src, alt, caption=None, extra_class="", full=None):
    classes = " ".join(part for part in ("zoomable", extra_class) if part)
    attrs = [
        f'class="{esc(classes)}"',
        f'src="{esc(src)}"',
        f'alt="{esc(alt)}"',
        'loading="lazy"',
        f'data-caption="{esc(caption or alt)}"',
    ]
    if full:
        attrs.append(f'data-full="{esc(full)}"')
    return "<img " + " ".join(attrs) + ">"


def asset_img(name, alt, caption=None, extra_class="", full=None):
    return zoom_img(f"assets/{name}", alt, caption, extra_class, full)


ROW_NOTES = {
    "x-of-t": ("通过", "通过", "通过", "三款均可辨。Md2Handwriting 的括号和 φ 明显带手写字形；Java 与 hfmath 更规整。"),
    "v-max": ("注意", "通过", "通过", "主输入采用兼容性较广的 <code>v_{\\mathrm{max}}</code>。Md2Handwriting 的小写 v 形似大写 V；Java 与 hfmath 清楚。"),
    "amplitude": ("注意", "通过", "通过", "0.08 小数点均可辨；Md2Handwriting 的 m 几乎紧贴数字，Java 与 hfmath 有空隙。"),
    "acceleration": ("注意", "通过", "通过", "Md2Handwriting 的等号和负号贴得很紧，近乎三横；ω 也形似 W。Java 与 hfmath 的符号层级更清楚。"),
    "period": ("通过", "通过", "通过", "根号横线均覆盖整个 m/k 分数；Md2Handwriting 的根号和分数线有抖动，范围仍可辨。"),
    "nested-fraction": ("注意", "通过", "通过", "三款都能区分内外分数线；Md2Handwriting 的分母明显更小更挤。"),
    "definite-integral": ("注意", "通过", "通过", "Md2Handwriting 的上下限 0/T 可见但挤在积分号旁，d 与 t 连写；Java 与 hfmath 的基线更清楚。"),
    "matrix": ("失败", "不支持", "通过", "只有 hfmath 正确画出 pmatrix 圆括号。Md2Handwriting 只留下两行两列字符，括号完全丢失；Java PaperFormula 在 \\begin 处拒绝。"),
    "piecewise": ("通过", "不支持", "失败", "Md2Handwriting 画出花括号和两行，≥ 正常；hfmath 结构正确但把 \\ge 原样显示；Java PaperFormula 不支持环境。"),
}
STATUS_CLASS = {"通过": "ok", "注意": "warn", "失败": "fail", "不支持": "block", "部分失败": "warn"}

MD2_SIZES = {
    "x-of-t": "641×105", "v-max": "268×85", "amplitude": "263×71", "acceleration": "201×57",
    "period": "259×138", "nested-fraction": "209×139", "definite-integral": "433×101",
    "matrix": "175×183", "piecewise": "785×225",
}


def img_note(ident, engine):
    return MD2_SIZES.get(ident, "") if engine == "md2" else ""


def engine_card(label, status, body, note, badge_class):
    return f"""
      <figure class="engine">
        <figcaption class="engine-head"><b>{label}</b><span class="tag {badge_class}">{status}</span></figcaption>
        <div class="figbox">{body}</div>
        <p class="engine-note">{note}</p>
      </figure>"""


formula_rows = []
for number, item in enumerate(FORMULAS, 1):
    ident = item["id"]
    md2_status, java_status, hf_status, find = ROW_NOTES[ident]
    md2_body = asset_img(f"md2-{ident}.png", f"Md2Handwriting {item['title']}")
    hf_body = asset_img(f"hfmath-{ident}.svg", f"hfmath {item['title']}", extra_class="svgimg")
    if ident in {"matrix", "piecewise"}:
        java_error = next(row["error"] for row in JAVA["items"] if row["id"] == ident)
        java_body = f'<div class="errorbox"><b>PaperFormula 拒绝</b><code>{esc(java_error)}</code></div>'
    else:
        java_body = asset_img(f"java-{ident}.png", f"Java PaperFormula {item['title']}")
    formula_rows.append(f"""
  <article class="formula-row" id="f-{ident}">
    <div class="formula-head">
      <span class="fnum">{number:02d}</span>
      <div><h3>{esc(item['title'])}</h3><code class="latex">{esc(item['latex'])}</code></div>
    </div>
    <div class="engine-grid">
      {engine_card('Md2Handwriting · 默认字体', md2_status, md2_body, f'名义 base 96 px；输出 {img_note(ident, "md2")}', STATUS_CLASS[md2_status])}
      {engine_card('Java PaperFormula · HEAD', java_status, java_body, f'名义字号 96 px；隔离调用，不改正式源码', STATUS_CLASS[java_status])}
      {engine_card('hfmath · 仓库 HEAD', hf_status, hf_body, f'SCALE 28；SVG 单线矢量，可放大', STATUS_CLASS[hf_status])}
    </div>
    <p class="row-summary"><b>本行结论：</b>{find}</p>
  </article>""")
manifest_sha = digest(REPORT / "assets-manifest.json")
sample_item = next(row for row in HF_HEAD["items"] if row["index"] == 12)
sample_hash = sample_item["authorSha256"]
sample_short = f"{sample_hash[:16]}…{sample_hash[-12:]}"

CSS = r"""
:root {
  --paper: #f1eee4; --paper2: #fbfaf5; --ink: #15233d; --muted: #5d6979;
  --line: #d9d5c7; --navy: #17385f; --blue: #0e6d97; --orange: #b55d20;
  --green: #1b7654; --red: #a43a34; --purple: #654586; --shadow: 0 8px 28px rgba(24,54,95,.08);
}
* { box-sizing: border-box; }
html { scroll-behavior: smooth; }
body {
  margin: 0; color: var(--ink);
  background: radial-gradient(circle at 10% 0%, rgba(235,213,160,.22), transparent 32rem), linear-gradient(180deg, #edeadf 0, var(--paper) 24rem, #f6f4ec 100%);
  font-family: "Microsoft YaHei", "Noto Sans CJK SC", "PingFang SC", "Segoe UI", sans-serif;
  font-size: 15px; line-height: 1.72;
}
a { color: var(--blue); text-decoration-thickness: 1px; text-underline-offset: 2px; }
a:hover { color: #084a70; }
code { font-family: Consolas, "Cascadia Mono", monospace; font-size: .9em; background: #eeece2; padding: 1px 4px; border-radius: 3px; }
.wrap { width: min(1400px, calc(100% - 36px)); margin: 0 auto; }
.topbar { position: sticky; top: 0; z-index: 50; border-bottom: 1px solid var(--line); background: rgba(251,250,245,.95); backdrop-filter: blur(8px); }
.topbar .wrap { display: flex; align-items: center; gap: 18px; padding: 8px 0; }
.brand { color: var(--navy); font-size: 12px; font-weight: 800; letter-spacing: .02em; white-space: nowrap; }
.nav { display: flex; flex-wrap: wrap; gap: 5px 14px; font-size: 12px; }
.nav a { color: #3d4e65; text-decoration: none; }
.nav a:hover { color: var(--blue); }
.hero { padding: 46px 0 30px; }
.eyebrow { color: var(--blue); font-size: 12px; font-weight: 800; letter-spacing: .12em; }
h1 { margin: 10px 0 12px; font-size: clamp(34px, 5vw, 58px); line-height: 1.14; letter-spacing: -.035em; color: var(--navy); }
h1 span { color: var(--orange); }
.lede { max-width: 1050px; font-size: 17px; color: #3d4e66; margin: 0 0 16px; }
.pills { display: flex; flex-wrap: wrap; gap: 8px; margin: 14px 0 20px; }
.pill { border: 1px solid #d9d4c5; background: rgba(255,255,255,.6); border-radius: 999px; padding: 5px 11px; font-size: 12px; color: #3f5067; }
.pill strong { color: var(--navy); margin-right: 4px; }
.kpis { display: grid; grid-template-columns: repeat(5, minmax(0,1fr)); gap: 10px; margin: 22px 0 6px; }
.kpi { border: 1px solid #dcd7c9; background: rgba(255,255,255,.64); border-radius: 12px; padding: 11px 14px; box-shadow: var(--shadow); }
.kpi b { display: block; color: var(--navy); font-size: 30px; line-height: 1.1; }
.kpi span { color: var(--muted); font-size: 12px; }
section { padding: 30px 0; border-top: 1px solid #ddd8ca; }
.section-head { display: flex; align-items: end; justify-content: space-between; gap: 28px; margin-bottom: 18px; }
.section-head h2 { margin: 0; font-size: clamp(25px, 3vw, 34px); line-height: 1.25; color: var(--navy); letter-spacing: -.02em; }
.section-head p { margin: 0; max-width: 760px; text-align: right; color: var(--muted); font-size: 13px; }
.callout { border-left: 4px solid var(--blue); background: rgba(255,255,255,.68); border-radius: 0 10px 10px 0; padding: 12px 16px; margin: 14px 0; font-size: 14px; }
.callout.orange { border-left-color: var(--orange); }
.callout.red { border-left-color: var(--red); background: #fff4ef; }
.callout.green { border-left-color: var(--green); background: #f2faf5; }
.callout p { margin: 4px 0; }
.grid2 { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 16px; }
.author-stack { display: grid; grid-template-columns: 1fr; gap: 16px; }
.grid3 { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); gap: 14px; }
.card { border: 1px solid var(--line); background: rgba(255,255,255,.64); border-radius: 14px; padding: 17px 19px; box-shadow: var(--shadow); min-width: 0; }
.card h3 { margin: 0 0 8px; font-size: 20px; color: var(--navy); }
.card h4 { margin: 14px 0 6px; font-size: 15px; color: var(--navy); }
.card p { margin: 7px 0; }
.muted { color: var(--muted); }
.small { font-size: 12px; color: var(--muted); }
.small img { max-width: 100%; height: auto; }
.tag { display: inline-block; border-radius: 999px; padding: 2px 8px; font-size: 11px; font-weight: 700; white-space: nowrap; }
.tag.run, .tag.ok { background: #e2f2e9; color: #176443; }
.tag.warn { background: #fff0d7; color: #8a5713; }
.tag.fail { background: #fae0de; color: #8c2f2b; }
.tag.block { background: #e8eaf3; color: #394e84; }
.tag.info { background: #e3eff7; color: #0b5e80; }
.table-wrap { overflow-x: auto; border: 1px solid var(--line); border-radius: 12px; background: rgba(255,255,255,.64); }
table { width: 100%; border-collapse: collapse; font-size: 12.5px; }
th, td { text-align: left; vertical-align: top; padding: 10px 11px; border-bottom: 1px solid #e3ded1; }
tr:last-child td { border-bottom: 0; }
th { background: #f0ece0; color: #3d4e65; font-size: 12px; }
td code { white-space: nowrap; }
.author-gallery { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); gap: 12px; margin-top: 12px; }
.figure { margin: 0; min-width: 0; }
.figbox, .figure .frame { border: 1px solid #e1dbcc; background: #fff; border-radius: 10px; padding: 10px; display: flex; align-items: center; justify-content: center; min-height: 86px; overflow: auto; }
.figure img { display: block; max-width: 100%; height: auto; cursor: zoom-in; }
.figure.preview img { width: 100%; }
.figure .svgimg { width: auto; max-width: 100%; }
.cap { margin: 7px 0 0; font-size: 12px; color: var(--muted); }
.cap b { color: var(--navy); }
.formula-row { border: 1px solid var(--line); background: rgba(255,255,255,.66); border-radius: 14px; padding: 14px 16px 15px; margin: 14px 0; box-shadow: var(--shadow); }
.formula-head { display: flex; gap: 12px; align-items: center; margin-bottom: 10px; }
.fnum { display: grid; place-items: center; width: 32px; height: 32px; border-radius: 50%; background: var(--navy); color: #fff; font-size: 12px; font-weight: 800; flex: 0 0 auto; }
.formula-head h3 { margin: 0 0 2px; font-size: 17px; color: var(--navy); }
.latex { display: inline-block; background: #f2efe5; padding: 2px 7px; color: #36485d; }
.engine-grid { display: grid; grid-template-columns: repeat(3,minmax(0,1fr)); gap: 10px; }
.engine { margin: 0; border: 1px solid #e2dccf; background: #fff; border-radius: 10px; padding: 10px; min-width: 0; }
.engine-head { display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-bottom: 7px; font-size: 12px; color: var(--navy); }
.engine .figbox { min-height: 118px; padding: 8px; }
.engine .figbox img { max-width: 100%; }
.engine .figbox .svgimg { width: auto; }
.engine-note { margin: 7px 0 0; font-size: 11.5px; color: var(--muted); }
.errorbox { color: #8c2f2b; background: #fff2ef; border-radius: 7px; padding: 12px; font-size: 12px; }
.errorbox code { display: block; background: transparent; padding: 0; margin-top: 5px; color: inherit; }
.row-summary { margin: 10px 0 0; padding-top: 9px; border-top: 1px dashed #ded8c8; font-size: 13px; color: #40516a; }
.check-table td:first-child { white-space: nowrap; font-weight: 700; color: var(--navy); }
.mix-grid { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 16px; }
.mix-card { border: 1px solid var(--line); background: #fff; border-radius: 14px; padding: 12px; box-shadow: var(--shadow); }
.mix-card h3 { margin: 2px 4px 10px; font-size: 18px; color: var(--navy); }
.mix-card .miximg { border: 1px solid #e2ddcf; border-radius: 8px; display: block; overflow: hidden; background: #faf9f3; }
.mix-card .miximg img { width: 100%; height: auto; display: block; cursor: zoom-in; }
.crop-grid { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 12px; margin-top: 14px; }
.crop-box { border: 1px solid var(--line); background: #faf9f3; border-radius: 10px; padding: 9px; }
.crop-title { margin: 0 0 8px; font-size: 12px; color: var(--muted); }
.crop-scroll { overflow: auto; max-height: 430px; border: 1px solid #e3ded0; background: #faf9f3; border-radius: 6px; }
.crop-scroll img { display: block; max-width: none; height: auto; cursor: zoom-in; }
.failure-grid { display: grid; grid-template-columns: repeat(2,minmax(0,1fr)); gap: 14px; }
.failure { border: 1px solid #e1d6ca; background: #fffdf8; border-radius: 13px; padding: 14px; min-width: 0; }
.failure.red { border-left: 4px solid var(--red); }
.failure.orange { border-left: 4px solid var(--orange); }
.failure h3 { margin: 0 0 7px; font-size: 16px; color: var(--navy); }
.failure p { margin: 5px 0; font-size: 13px; }
.failure .figbox { margin: 9px 0; background: #fff; }
.failure .figbox img { max-width: 100%; height: auto; }
.failure .author-crop { width: 100%; height: auto; display: block; cursor: zoom-in; }
.baseline-layout { display: grid; grid-template-columns: 280px 1fr; gap: 20px; align-items: start; }
.baseline-layout .frame { background: #fff; border: 1px solid #e1dbcc; border-radius: 10px; padding: 9px; }
.baseline-layout img { width: 100%; height: auto; display: block; cursor: zoom-in; }
.baseline-layout .small img { width: auto; max-width: 100%; display: block; margin-top: 10px; }
details { margin: 10px 0; border: 1px solid var(--line); border-radius: 10px; background: rgba(255,255,255,.56); }
summary { cursor: pointer; padding: 9px 13px; color: var(--navy); font-weight: 700; }
details > div, details > p { padding: 0 13px 10px; }
pre { white-space: pre-wrap; word-break: break-word; background: #f0ede3; border-radius: 8px; padding: 11px 13px; font-size: 12px; overflow-x: auto; line-height: 1.55; }
.hash { font-family: Consolas, monospace; font-size: 11.5px; word-break: break-all; background: #eeebe1; padding: 1px 4px; border-radius: 3px; }
.kv { display: grid; grid-template-columns: max-content 1fr; gap: 4px 12px; font-size: 12.5px; }
.kv dt { color: var(--muted); }
.kv dd { margin: 0; }
ul.clean { margin: 6px 0 0; padding-left: 20px; }
ul.clean li { margin: 4px 0; }
footer { padding: 25px 0 45px; color: var(--muted); font-size: 12px; }
footer .wrap { border-top: 1px solid var(--line); padding-top: 16px; display: flex; flex-wrap: wrap; justify-content: space-between; gap: 12px; }
img.zoomable:focus { outline: 3px solid rgba(14,109,151,.35); outline-offset: 2px; }
dialog#lightbox { width: 96vw; height: 94vh; max-width: none; max-height: none; border: 0; border-radius: 12px; padding: 0; background: #1c2534; color: #fff; overflow: hidden; box-shadow: 0 24px 80px rgba(0,0,0,.5); }
dialog#lightbox::backdrop { background: rgba(8,14,24,.82); }
.lb-head { display: flex; align-items: center; gap: 10px; height: 54px; padding: 0 12px; background: #192331; }
.lb-title { flex: 1; min-width: 0; font-size: 12px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.lb-tools { display: flex; flex-wrap: wrap; gap: 5px; justify-content: flex-end; }
.lb-tools button { border: 1px solid #475569; background: #263245; color: #fff; border-radius: 6px; padding: 4px 8px; font-size: 11px; cursor: pointer; }
.lb-tools button:hover { background: #34445d; }
.lb-tools button.primary { background: #0e6d97; border-color: #0e6d97; }
#lb-stage { height: calc(100% - 54px); overflow: auto; background: #fff; padding: 24px; cursor: zoom-out; text-align: center; }
#lb-img { display: block; margin: 0 auto; max-width: none; height: auto; background: #fff; }
@media (max-width: 1100px) {
  .kpis { grid-template-columns: repeat(3,minmax(0,1fr)); }
  .grid2, .mix-grid, .failure-grid { grid-template-columns: 1fr; }
  .engine-grid { grid-template-columns: 1fr; }
  .author-gallery { grid-template-columns: repeat(2,minmax(0,1fr)); }
  .section-head { display: block; }
  .section-head p { text-align: left; margin-top: 8px; }
}
@media (max-width: 760px) {
  .wrap { width: min(100% - 22px, 1400px); }
  .topbar .wrap { align-items: flex-start; flex-direction: column; gap: 4px; padding: 8px 0; }
  .kpis { grid-template-columns: repeat(2,minmax(0,1fr)); }
  .grid3, .author-gallery, .crop-grid { grid-template-columns: 1fr; }
  .baseline-layout { grid-template-columns: 1fr; }
  .baseline-layout .frame { width: 444px; max-width: 100%; }
  .lb-tools button { padding: 4px 6px; }
}
"""

JS = r"""
(() => {
  const dialog = document.getElementById("lightbox");
  const stage = document.getElementById("lb-stage");
  const img = document.getElementById("lb-img");
  const title = document.getElementById("lb-title");
  let natW = 0, natH = 0, base = 0, zoom = 1;

  function apply() {
    if (!base) return;
    img.style.width = Math.round(base * zoom) + "px";
    img.style.height = "auto";
  }

  function fit() {
    if (!natW || !natH) return;
    const sw = Math.max(180, stage.clientWidth - 56);
    const sh = Math.max(180, stage.clientHeight - 56);
    base = Math.max(60, natW * Math.min(sw / natW, sh / natH, 1));
    zoom = 1;
    apply();
  }

  function loaded() {
    natW = img.naturalWidth || img.width || 800;
    natH = img.naturalHeight || img.height || 600;
    fit();
  }

  img.addEventListener("load", loaded);
  document.querySelectorAll("img.zoomable").forEach((node) => {
    node.addEventListener("click", () => {
      const full = node.dataset.full || node.getAttribute("src");
      const caption = node.dataset.caption || node.alt || "原图";
      natW = 0; natH = 0; base = 0; zoom = 1;
      img.removeAttribute("style");
      img.alt = caption;
      title.textContent = caption;
      img.src = full;
      if (typeof dialog.showModal === "function") dialog.showModal();
      else window.open(full, "_blank", "noopener");
      if (img.complete) loaded();
    });
  });
  document.getElementById("lb-close").addEventListener("click", () => dialog.close());
  document.getElementById("lb-fit").addEventListener("click", fit);
  document.getElementById("lb-actual").addEventListener("click", () => {
    if (!natW) return;
    base = natW; zoom = 1; apply();
  });
  document.getElementById("lb-in").addEventListener("click", () => { zoom *= 1.25; apply(); });
  document.getElementById("lb-out").addEventListener("click", () => { zoom = Math.max(0.1, zoom / 1.25); apply(); });
  document.getElementById("lb-open").addEventListener("click", () => window.open(img.src, "_blank", "noopener"));
  stage.addEventListener("click", (event) => { if (event.target === stage) dialog.close(); });
  window.addEventListener("resize", () => { if (dialog.open && zoom === 1) fit(); });
})();
"""


def command_block(text):
    return f"<pre>{esc(text)}</pre>"


def main():
    candidate_rows = [
        (
            '<a href="https://github.com/Feynman724/holograph" target="_blank" rel="noopener">Holograph</a>',
            "SDT 神经笔迹 + MathWriting 符号；XeLaTeX/TikZ 排版，CPU 预设手迹",
            "7fbcc3b5",
            "Python 3.10+；XeLaTeX/TeX Live；pypandoc_binary、PyMuPDF；约 210 MB 预设数据",
            "代码 MIT；预设/符号数据 CC BY-NC-SA 4.0；PyMuPDF AGPL-3.0；pandoc GPL",
            '<span class="tag block">未跑</span> 缺 XeLaTeX/Pandoc；210 MB 数据未下载、依赖与数据许可需集中确认',
        ),
        (
            '<a href="https://github.com/PlyusWang/Md2Handwriting" target="_blank" rel="noopener">Md2Handwriting</a>',
            "轻量 LaTeX 排版 + handright 字形 + 程序手绘结构线；直接手写风格",
            "d6a2260e",
            "Python 3.13；handright 8.2.0；Pillow&lt;11；matplotlib/numpy/fonttools；本地字体",
            "代码 MIT；字体仅有名称/版权元数据，未见单独字体许可",
            '<span class="tag run">实跑</span> 9/9 公式；作者 sample.md 本机运行',
        ),
        (
            '<a href="https://github.com/LingDong-/hfmath" target="_blank" rel="noopener">hfmath</a>',
            "LaTeX → Hershey 单线矢量 SVG；无字体加载",
            "repo HEAD 7a34aa2c<br>npm 0.0.2",
            "Node 26；无运行时依赖；约 158 KB CJS；完全离线",
            "package.json 声明 ISC；发布包与仓库均无独立 LICENSE 文件",
            '<span class="tag run">实跑</span> 9/9 公式；26/26 作者样例字节一致',
        ),
        (
            '<a href="https://github.com/Echo-Denia/InkWrite" target="_blank" rel="noopener">InkWrite</a>',
            "XeLaTeX 排版 + 手写字体制作/笔记生成",
            "9b263008",
            "XeLaTeX、PyMuPDF 等（本机未安装）",
            "当前 LICENSE：PolyForm Noncommercial 1.0.0 AND LicenseRef-MITNC-1.1（2026-12-29 起；旧版本 CC BY-NC 4.0）",
            '<span class="tag block">未跑</span> 缺 TeX；许可证为非商业+额外限制，不是 OSI 开源',
        ),
        (
            '<a href="https://github.com/lihuss/Tex2Hand" target="_blank" rel="noopener">Tex2Hand</a>',
            "XeLaTeX→PDF→SVG 路径 + Handright 风格扰动",
            "6acc1aab",
            "xelatex、xeCJK、tikz、mathastext、pdftocairo、ImageMagick",
            "仓库未声明许可证（GitHub API license=NONE）",
            '<span class="tag block">未跑</span> 缺工具链；许可不清',
        ),
        (
            '<a href="https://github.com/lunlu/math2image" target="_blank" rel="noopener">math2image</a>',
            "LaTeX 文本→图片；手写效果是字体/图像扰动",
            "8a3eac6c",
            "Python、LaTeX 发行版、Poppler",
            "MIT",
            '<span class="tag block">未跑</span> 缺 TeX/Poppler；不是笔迹生成器',
        ),
        (
            '<a href="https://github.com/Ryan-Big-Data-grade24-scut/latex_to_handwritten" target="_blank" rel="noopener">latex_to_handwritten</a>',
            "Python 字形/随机抖动；PNG/JPG/SVG",
            "19e38dc4",
            "Python、matplotlib 等",
            "README 称 MIT，仓库无 LICENSE 文件（GitHub API license=NONE）",
            '<span class="tag block">未跑</span> 许可文件缺口；方法与 Md2Handwriting 同属字体抖动类',
        ),
        (
            '<a href="https://github.com/crh2007530/RealInk" target="_blank" rel="noopener">RealInk</a>',
            "纯前端手写笔记/LaTeX 公式合成；26 字体",
            "8c08854b",
            "浏览器；仓库约 74 MB",
            "无 LICENSE（GitHub API license=NONE）",
            '<span class="tag block">未跑</span> 许可不清',
        ),
        (
            '<a href="https://github.com/RightLoop/Text_to_HandWriting_Support_LaTex" target="_blank" rel="noopener">Text_to_HandWriting_Support_LaTex</a>',
            "Electron/Vite 离线笔记；公式结构手绘矢量",
            "64baba5a",
            "Node/Electron；浏览器运行时",
            "无 LICENSE（GitHub API license=NONE）",
            '<span class="tag block">未跑</span> 许可不清',
        ),
        (
            '<a href="https://github.com/CmAsterr/md2handwriting" target="_blank" rel="noopener">CmAsterr/md2handwriting</a>',
            "浏览器 Markdown/LaTeX→纸面手写；同名但不同实现",
            "fa3539e3",
            "浏览器；仓库约 142 MB",
            "无 LICENSE（GitHub API license=NONE）",
            '<span class="tag block">未跑</span> 许可不清；与 PlyusWang/Md2Handwriting 不是同一项目',
        ),
    ]
    candidate_html = "\n".join(
        "<tr>" + "".join(
            f"<td>{cell}</td>" for cell in row
        ) + "</tr>"
        for row in candidate_rows
    )

    checklist_rows = [
        ("数字与小数点", "0.08 可辨；单位 m 贴得很紧", "通过；0.08 m 有空隙", "通过；数字间距清楚"),
        ("负号", "− 可见，但 = 与 − 贴近，近似三横；ω 形似 W", "通过", "通过"),
        ("上下标", "v_max、ω²、积分上下限可辨；积分限偏挤", "通过", "通过"),
        ("根号范围", "横线覆盖整个 m/k 分数，但手写抖动", "通过", "通过"),
        ("希腊字母", "ω、φ、π、Δ 可辨，\u03c6 有手写字形", "通过", "通过"),
        ("括号/矩阵", "普通括号可读；pmatrix 圆括号丢失", "pmatrix/cases 环境不支持；其它括号正常", "pmatrix 正常；\\left/\\right 正常；\\bigl 未映射"),
        ("分数歧义", "嵌套分数可区分内外分数线；分母偏小", "通过；分数线清晰", "通过；分数线和根号清楚"),
        ("分段函数", "有花括号、两行和 ≥；可读", "不支持 \\begin", "花括号/两行正确；\\ge 原样显示"),
        ("笔宽与基线", "字形抖动、粗细不定，基线轻微起伏；积分号和上标偏挤", "印刷感手写字体，基线稳定，字形较粗", "统一单线宽，无压力变化；基线规整"),
    ]
    checklist_html = "\n".join(
        "<tr>" + "".join(f"<td>{cell}</td>" for cell in row) + "</tr>" for row in checklist_rows
    )

    formula_note = (
        f"统一输入文件 <code>tools/p0/formula-r13/inputs/unified-formulas.json</code>；"
        f"SHA-256 <span class=\"hash\">{esc(digest(ROOT / 'tools/p0/formula-r13/inputs/unified-formulas.json'))}</span>。"
        "每条公式在三个引擎上单独渲染。Md2Handwriting 与 Java 的名义字号为 96 px；hfmath 使用 SCALE_X/SCALE_Y=28 的 SVG 坐标。"
        "不同引擎的字体设计不同，页内显示按列宽自适应；所有文件可点击放大到 1:1。"
    )
    manifest_note = (
        f"本报告共 <b>{len(MANIFEST)}</b> 个本地资产；<code>assets-manifest.json</code> 的 SHA-256 "
        f"<span class=\"hash\">{esc(manifest_sha)}</span>。"
    )
    docs_links = (
        '<a href="../../../../docs/research/formula-r13.md">研究稿</a> · '
        '<a href="../../../../tools/p0/formula-r13/README.md">复现说明</a> · '
        '<a href="../../../../docs/agents/round13/agent-e/REPORT.md">E 线封版报告</a>'
    )

    hf_author_sample = asset_img(
        "author-hfmath-sample-012.svg", "hfmath 作者样例 samples/012.svg",
        "作者 samples/012.svg（仓库 HEAD 提供）", "svgimg",
    )
    hf_local_sample = asset_img(
        "local-hfmath-sample-012.svg", "hfmath 本机复现 012.svg",
        "本机 Reproduce-Hfmath-Samples 输出的 012.svg；与作者 Git blob 字节一致", "svgimg",
    )
    md2_sample_page = asset_img(
        "local-md2-author-sample-preview.jpg", "Md2Handwriting 本机运行作者 sample.md 的页面",
        "本机运行作者 sample.md（print、2x）的整页缩略图；点击看 2480×3508 原图",
        "preview",
        "assets/local-md2-author-sample.png",
    )
    md2_unified_page = asset_img(
        "local-md2-unified-page-preview.jpg", "Md2Handwriting 本机运行 unified-sheet.md 的原生页面",
        "Md2Handwriting 原生整页（unified-sheet.md，print、2x）缩略图",
        "preview",
        "assets/local-md2-unified-page.png",
    )
    md2_default_fonts_note = (
        "作者默认运行使用仓库内 <code>香蕉闻雪灵感体.otf</code>（3,281,036 B，"
        "SHA-256 <span class=\"hash\">631158842EC3821BD1141A25BA513CE5947B5765F92D56DC980D249A7058A8CC</span>），"
        "数学符号使用 <code>PhotoHandMath.ttf</code>（15,696 B；名称表写“Photo Hand Math; extracted from photo”）。"
        "仓库代码有 MIT LICENSE，但这两个字体没有单独许可文件；名称表有版权/字体名，未见明确许可条目。"
        "因此本报告只把它们作为研究对照，不视为可再分发字体。"
    )
    md2_system_note = (
        "许可回退探针：<code>--font C:\\Windows\\Fonts\\segoepr.ttf --no-math-font</code>，不加载仓库字体的数学符号表。"
        "9/9 公式仍可生成（最后一次 3.419 s / 86.8 MiB），但字形更规整、符号由系统字体回退；"
        "这只是“更清晰的字体来源”，不等于字体许可已全部解决。"
    )
    hfmath_note = (
        "hfmath 是单线 Hershey 字形，不是训练出的手写轨迹；优点是零运行时依赖、矢量、结构覆盖好；"
        "缺点是字形机械、笔宽恒定、\\ge/\\max/\\bigl 等命令未映射。"
        "仓库 HEAD 与 npm 0.0.2 在 9 条统一公式上的输出字节一致；作者样例仓库 HEAD 26/26、npm 0.0.2 25/26。"
    )

    page = f"""<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>R13 DPSK E · LaTeX 手写数学公式与中文混排</title>
  <style>{CSS}</style>
</head>
<body>
<header class="topbar">
  <div class="wrap">
    <div class="brand">QuietCampus · R13 / DPSK E</div>
    <nav class="nav">
      <a href="#overview">结论</a><a href="#candidates">候选</a><a href="#authors">作者原例</a>
      <a href="#reproduce">本机复现</a><a href="#formulas">统一公式</a><a href="#checks">核对</a>
      <a href="#mixed">汉字混排</a><a href="#failures">失败</a><a href="#baseline">Java 基线</a>
      <a href="#resources">资源/复现</a><a href="#decision">选型</a>
    </nav>
  </div>
</header>
<main class="wrap" id="top">
  <section class="hero" id="overview">
    <div class="eyebrow">第十三轮 · 独立手写数学公式复现 · DPSK E</div>
    <h1>LaTeX 到手写公式：<br><span>作者原例、本机结果与失败边界。</span></h1>
    <p class="lede">本页把两条不同技术路线的真实本机结果放在一起：Md2Handwriting（轻量 LaTeX 排版 + 手写字形/程序结构线）与 hfmath（Hershey 单线矢量）。统一输入有 9 条公式，另给了 Java PaperFormula 基线、Bimo 与 PenGPT 两种保留汉字的混排，以及故意保留的失败样本。所有图像和脚本都来自本机，页面不加载远程脚本、字体或图片。</p>
    <div class="pills">
      <span class="pill"><strong>日期</strong>2026-12-31</span>
      <span class="pill"><strong>状态</strong>{STATUS} · 独立实验；非正式接入</span>
      <span class="pill"><strong>环境</strong>Windows 11 x64 / CPU</span>
      <span class="pill"><strong>输入</strong>公开材料 + 合成稿 + 上轮保留汉字权重</span>
      <span class="pill"><strong>正式渲染器</strong>未改</span>
    </div>
    <div class="kpis">
      <div class="kpi"><b>2</b><span>本机跑通的方案</span></div>
      <div class="kpi"><b>26/26</b><span>hfmath 仓库 HEAD 作者样例字节一致</span></div>
      <div class="kpi"><b>9</b><span>统一 LaTeX 公式（×3 引擎）</span></div>
      <div class="kpi"><b>2</b><span>Bimo / PenGPT 汉字混排页（外部拼排）</span></div>
      <div class="kpi"><b>0</b><span>正式渲染器 / POM / 公共接口改动</span></div>
    </div>
    <div class="callout">
      <p><b>一句话结论：</b>如果只看结构覆盖和稳定复现，hfmath 最强；如果坚持“手写风格”且希望本机直接跑，Md2Handwriting 是唯一直接生成手写样式公式的方案；如果坚持真实笔迹轨迹，Holograph 是最相关候选，但本轮因缺 XeLaTeX/Pandoc、约 210 MB 数据和额外许可确认而未跑。现有 Java PaperFormula 仍是可读性和结构正确性的基线，但它拒绝整页矩阵/分段环境。</p>
    </div>
    <div class="callout orange">
      <p><b>不夸大：</b>hfmath 的单线 Hershey 不是手写模型；Md2Handwriting 的“手写”主要是字体+扰动+程序结构线，不是神经笔迹；Bimo 与 PenGPT 只负责汉字，混排页的公式、版面和缩放均由本线脚本插入，不是它们或 Md2Handwriting 的原生整页混排。三款新公式方案都没有经过正式产品接入、许可签署或 OCR/用户验收。</p>
    </div>
  </section>

  <section id="candidates">
    <div class="section-head">
      <h2>候选、官方实现与许可</h2>
      <p>以 GitHub 官方仓库、仓库内 LICENSE/README、npm 元数据和本机环境为准。状态为 2026-12-31 的固定提交快照；同名项目不混写，识别模型与结构排版器单列。</p>
    </div>
    <div class="table-wrap">
      <table>
        <thead><tr><th>项目</th><th>类型 / 机制</th><th>固定版本</th><th>权重、字体、依赖和运行条件</th><th>代码 / 权重 / 字体许可</th><th>本轮处理</th></tr></thead>
        <tbody>
        {candidate_html}
        </tbody>
      </table>
    </div>
    <div class="callout blue">
      <p><b>类型甄别：</b>UniMERNet、TrOCR Math 等是“图片 → LaTeX”的识别方向，不是 LaTeX → 手写生成；MathWriting 是手写数学轨迹/符号数据集（Holograph 的符号来源，CC BY-NC-SA 4.0），不是端到端生成器；JLaTeXMath、KaTeX、MathJax 只做结构排版，不产生手写；本项目的 <code>PaperFormula</code> 是受限的自研结构排版器，既不是开源生成模型，也不是 JLaTeXMath。</p>
    </div>
    <div class="callout green">
      <p><b>优先候选理由：</b>Holograph 的笔迹最接近目标，但起步依赖 XeLaTeX/Pandoc 和约 210 MB 数据包，且需先确认非商业数据与 AGPL 依赖的使用边界；Md2Handwriting 许可代码清晰、能直接跑且公式结构足够覆盖本轮；hfmath 零依赖、可复现性最好，适合做结构基线而非手写基线。Inkzi 继续停用；Bimo 与 PenGPT 只作为保留汉字混排的输入。</p>
    </div>
  </section>

  <section id="authors">
    <div class="section-head">
      <h2>作者声明与作者原例</h2>
      <p>这里展示的是作者仓库已有示例，不是本机结果。作者没有给出与本机统一样例相同的输入，因此不把这些示例当作统一稿。</p>
    </div>
    <div class="author-stack">
      <article class="card">
        <h3>Md2Handwriting <span class="tag run">直接手写风格</span></h3>
        <p class="muted">官方实现：<a href="https://github.com/PlyusWang/Md2Handwriting" target="_blank" rel="noopener">PlyusWang/Md2Handwriting</a> · commit <code>d6a2260e</code> · 代码 MIT</p>
        <p><b>作者声明原文：</b>“这个脚本读取 Markdown 文件，公式会先做轻量 LaTeX 排版，再把中文、英文、数字、数学符号和结构线分别处理，最后可以导出为拍摄效果或打印效果。”</p>
        <p class="small">作者仓库把示例页放在 <code>outputs/</code> 下（1.1、1.2、1.3）。仓库没有把这些页面与某个具体 Markdown 输入一一绑定；因此这里只标为作者原例，不声称“本机同输入复现”。</p>
        <div class="author-gallery">
          <figure class="figure preview"><div class="frame">{asset_img('author-md2-1.1-preview.jpg', 'Md2Handwriting 作者样例 1.1', '作者样例 1.1（仓库 outputs/1.1_print_001.png）', 'preview', 'assets/author-md2-1.1.png')}</div><figcaption class="cap"><b>作者原例 1.1</b><br>单击看原图</figcaption></figure>
          <figure class="figure preview"><div class="frame">{asset_img('author-md2-1.2-preview.jpg', 'Md2Handwriting 作者样例 1.2', '作者样例 1.2（仓库 outputs/1.2_print_001.png）', 'preview', 'assets/author-md2-1.2.png')}</div><figcaption class="cap"><b>作者原例 1.2</b><br>其中可见 <code>Longrightarrow</code> 被写成字母</figcaption></figure>
          <figure class="figure preview"><div class="frame">{asset_img('author-md2-1.3-preview.jpg', 'Md2Handwriting 作者样例 1.3', '作者样例 1.3（仓库 outputs/1.3_print_001.png）', 'preview', 'assets/author-md2-1.3.png')}</div><figcaption class="cap"><b>作者原例 1.3</b><br>单击看原图</figcaption></figure>
        </div>
      </article>
      <article class="card">
        <h3>hfmath <span class="tag run">单线矢量</span></h3>
        <p class="muted">官方实现：<a href="https://github.com/LingDong-/hfmath" target="_blank" rel="noopener">LingDong-/hfmath</a>（仓库 HEAD <code>7a34aa2c</code>）· npm <code>hfmath@0.0.2</code> · ISC 声明</p>
        <p><b>作者声明原文：</b>“Render LaTeX math with Hershey Fonts.”“~140 KB script with no dependencies: LaTeX goes in, SVG paths comes out.” README 展示了嵌套分数、矩阵、对齐等示例；实现使用单线 Hershey 字形，不是手写模型。</p>
        <div class="author-gallery" style="grid-template-columns:repeat(2,minmax(0,1fr));">
          <figure class="figure"><div class="frame">{asset_img('author-hfmath-matrix.svg', 'hfmath 作者矩阵示例', '作者 assets/matrix.svg', 'svgimg')}</div><figcaption class="cap"><b>作者矩阵示例</b><br>assets/matrix.svg</figcaption></figure>
          <figure class="figure"><div class="frame">{asset_img('author-hfmath-nest-frac.svg', 'hfmath 作者嵌套分数示例', '作者 assets/nest-frac.svg', 'svgimg')}</div><figcaption class="cap"><b>嵌套分数</b><br>assets/nest-frac.svg</figcaption></figure>
          <figure class="figure"><div class="frame">{asset_img('author-hfmath-int.svg', 'hfmath 作者积分示例', '作者 assets/int.svg', 'svgimg')}</div><figcaption class="cap"><b>积分示例</b><br>assets/int.svg</figcaption></figure>
          <figure class="figure"><div class="frame">{asset_img('author-hfmath-gaussian.svg', 'hfmath 作者高斯示例', '作者 assets/gaussian.svg', 'svgimg')}</div><figcaption class="cap"><b>高斯函数</b><br>assets/gaussian.svg</figcaption></figure>
        </div>
        <p class="small">许可注意：仓库与 npm 包都没有独立 LICENSE 文件，许可结论来自 <code>package.json</code> 的 <code>"license": "ISC"</code>。这在研究对照中可用，但正式再分发前应要求上游补全许可证文本。</p>
      </article>
    </div>
    <article class="card" style="margin-top:14px; border-left:4px solid var(--orange);">
      <h3>Holograph · 未跑的首选成熟路线</h3>
      <p class="muted"><a href="https://github.com/Feynman724/holograph" target="_blank" rel="noopener">Feynman724/holograph</a> · code commit <code>7fbcc3b5</code> · v0.1.0</p>
      <p><b>作者声明要点（改写）：</b>中文、字母和数字由 SDT 神经网络逐笔生成，数学符号来自 MathWriting 的真实手写笔画；README 给出 15 套预设手迹，预设只需 CPU，XeLaTeX 负责公式/表格/TikZ 排版。</p>
      <p><b>首个阻塞点：</b>本机没有 XeLaTeX、Pandoc；运行还需要 <code>pypandoc_binary</code>、PyMuPDF（AGPL-3.0）等 Python 依赖，以及约 210 MB 预设数据包。按本轮要求，大文件和额外许可/依赖需要先集中向用户确认；所以本轮没有下载数据、没有安装 TeX、没有运行 Holograph、也没有对其效果下结论。它是下一轮最值得补的候选。</p>
    </article>
  </section>

  <section id="reproduce">
    <div class="section-head">
      <h2>本机复现：作者样例与统一输入</h2>
      <p>本机结果与作者页面、作者声明分开。时间包含进程启动/模型加载，是单次墙钟；峰值 RSS 由现有 Measure-Process.py 采样。</p>
    </div>
    <div class="grid2">
      <article class="card">
        <h3>hfmath 0.0.2 <span class="tag run">可见字节级校验</span></h3>
        <p>仓库 HEAD <code>7a34aa2c1bfe9bff8578f1ba5ef1162adf4a0d15</code> 的 <code>dist/hfmath.js</code> 对本机可跑的 9 条公式全部成功生成 SVG。用它复跑作者 <code>tools/tests.md</code> 的 26 个样例，并以 Git blob（避免 Windows 检出 CRLF 影响）对比：<b>26/26 字节相同</b>。npm 0.0.2 tarball 对同样的统一公式输出字节一致，但作者样例匹配 <b>25/26</b>（仅 <code>025.svg</code> 不同）。</p>
        <div class="grid2">
          <figure class="figure"><div class="frame">{hf_author_sample}</div><figcaption class="cap"><b>作者 samples/012.svg</b><br>README 的长连分数示例</figcaption></figure>
          <figure class="figure"><div class="frame">{hf_local_sample}</div><figcaption class="cap"><b>本机 012.svg</b><br>字节相同，SHA-256 {esc(sample_short)}</figcaption></figure>
        </div>
        <p class="small">来源：<code>tools/p0/formula-r13/Reproduce-Hfmath-Samples.cjs</code>；node 无运行时依赖；9 条公式单次进程实测约 0.25 s / 65.0 MiB。本地命令与哈希见下方“资源和复现”。</p>
        <p class="small">版本警示：仓库 HEAD 与 npm 0.0.2 的 dist 文件字节不同；本轮用 HEAD 作为作者样例复现版本，同时保留 npm tarball 对比。两者统一公式输出相同。</p>
      </article>
      <article class="card">
        <h3>Md2Handwriting <span class="tag run">直接手写风格</span></h3>
        <p><b>作者 sample.md 的本机运行：</b>官方 CLI，<code>--no-gui --mode print --export-scale 2 --export-dpi 300</code>；生成 1 页、2480×3508 PNG，实测 4.429 s / 315.5 MiB（另有统一公式页 2.189 s / 206.1 MiB）。</p>
        <figure class="figure">{md2_sample_page}<figcaption class="cap"><b>本机运行作者 sample.md</b>（缩略图；点击看原尺寸）<br>它是作者公开输入的本机输出；作者 outputs/1.1–1.3 没有给出对应输入，不能称已逐字节复现这些页面。</figcaption></figure>
        <figure class="figure" style="margin-top:12px">{md2_unified_page}<figcaption class="cap"><b>本机统一公式原生页</b>（unified-sheet.md，缩略图）<br>md2 的 9 条公式逐项输出也全部成功；矩阵圆括号丢失的细节见统一公式和失败样本。</figcaption></figure>
      </article>
    </div>
    <div class="callout orange">
      <p><b>Md2Handwriting 字体与许可：</b>{md2_default_fonts_note}</p>
      <p><b>同机系统字体回退：</b>{md2_system_note}</p>
    </div>
    <div class="grid3" style="margin-top:12px">
      <figure class="figure"><div class="frame">{asset_img('md2-system-x-of-t.png', '系统字体回退 x(t)')}</div><figcaption class="cap">系统字体回退：x(t) 公式；更大的字形与更规整的书写感。</figcaption></figure>
      <figure class="figure"><div class="frame">{asset_img('md2-system-nested-fraction.png', '系统字体回退嵌套分数')}</div><figcaption class="cap">系统字体回退：嵌套分数。与作者默认字体不同，不能混称为同一结果。</figcaption></figure>
      <figure class="figure"><div class="frame">{asset_img('md2-system-matrix.png', '系统字体回退矩阵')}</div><figcaption class="cap">系统字体回退：矩阵依旧丢失 pmatrix 括号；换字体不能修复解析/语义缺口。</figcaption></figure>
    </div>
  </section>

  <section id="formulas">
    <div class="section-head">
      <h2>统一公式对照</h2>
      <p>{formula_note}</p>
    </div>
    {''.join(formula_rows)}
  </section>

  <section id="checks">
    <div class="section-head">
      <h2>负号、小数点、上下标、根号范围与括号核对</h2>
      <p>逐项看本机 96 px 名义输出与放大图；“通过”只代表本机目检可辨，不代表 OCR、用户或教学验收。</p>
    </div>
    <div class="table-wrap">
      <table class="check-table">
        <thead><tr><th>核对点</th><th>Md2Handwriting（默认字体）</th><th>Java PaperFormula</th><th>hfmath</th></tr></thead>
        <tbody>{checklist_html}</tbody>
      </table>
    </div>
    <div class="callout red">
      <p><b>最容易误判的地方：</b>Md2Handwriting 的 <code>pmatrix</code> 环境会“成功返回”一张图，但只留下两行字符，没有渲染圆括号；hfmath 遇到未映射命令也会“成功返回”SVG，但把 <code>\\ge</code>、<code>\\max</code>、<code>\\bigl</code> 画成字面文本。两者都属于静默错渲染，不能只看退出码。</p>
    </div>
  </section>

  <section id="mixed">
    <div class="section-head">
      <h2>Bimo 与 PenGPT 汉字混排（同一份合成笔记）</h2>
      <p>汉字来自用户保留的两套模型；公式全部使用同一个 Md2Handwriting 默认输出。两页都由本线脚本按行拼排，不能称为任一模型的原生混排。</p>
    </div>
    <div class="mix-grid">
      <article class="mix-card">
        <h3>Bimo 汉字 × Md2Handwriting 公式</h3>
        <div class="miximg">{asset_img('mixed-bimo.png', 'Bimo 中文与公式外部拼排页', 'Bimo 中文与 Md2Handwriting 公式外部拼排页')}</div>
        <p class="cap"><b>Bimo：</b>官方 Bimo 0.1.0、R12 保留权重、中文 5 行连续页面，原输出 1400×1800；本机重跑 26.013 s / 314.8 MiB。中文行按墨迹逐行裁切，外部插入公式；保留原句序。</p>
      </article>
      <article class="mix-card">
        <h3>PenGPT 汉字 × Md2Handwriting 公式</h3>
        <div class="miximg">{asset_img('mixed-pengpt.png', 'PenGPT 中文与公式外部拼排页', 'PenGPT 中文与 Md2Handwriting 公式外部拼排页')}</div>
        <p class="cap"><b>PenGPT-Chinese：</b>官方补丁 v0.1 与 R12 保留 5.2M CPU checkpoint；单个汉字提示，按 360 px/unit 绘制，5 行独立生成；本机重跑 65.608 s / 338.1 MiB。字间距和换行由本线排版器完成。</p>
      </article>
    </div>
    <div class="callout">
      <p><b>合成中文笔记输入（两页完全相同）：</b><code>简谐运动 / 质点沿水平直线振动 / 位移回到原值时速度最大 / 加速度方向与位移方向相反 / 周期由质量和劲度系数决定</code>。两页共用的公式是 <code>x(t)=A\\cos(\\omega t+\\varphi)</code>、<code>v_&#123;\\mathrm&#123;max&#125;&#125;=A\\omega</code>、<code>A=0.08\\,\\mathrm&#123;m&#125;</code>、<code>a=-\\omega^2x</code>、<code>T=2\\pi\\sqrt&#123;\\frac&#123;m&#125;&#123;k&#125;&#125;</code>；均由 Md2Handwriting 在 96 px 名义字号下单独渲染。</p>
      <p><b>拼排事实：</b>Bimo 页面由官方 SVG 经 Edge 以 2x 光栅化后取 5 行，0.60 缩放后按原顺序插入公式；PenGPT 各行由本线 <code>Render-PenGPT-Lines.py</code> 生成，0.85 缩放。公式和中文行均未改字。两页为 1500×1714 PNG 的外部版式。</p>
      <p><b>目检结论：</b>Bimo 汉字更接近可读的日常硬笔，公式的粗黑字形与 Bimo 的细笔迹不一致；PenGPT 汉字更连笔/草写，读字负担更大。Bimo 原输出第 4 行有一处额外红色笔迹（来源：Bimo 原图，不是公式合成产生）。这些混排只能证明“可以拼在一起”，不能证明同一模型学会了中英文和公式的一致笔迹。</p>
    </div>
    <div class="crop-grid">
      <div class="crop-box"><div class="crop-title">Bimo 混排上部 · 1:1 原始像素（容器可滚动）</div><div class="crop-scroll">{asset_img('mixed-top-bimo.png', 'Bimo 混排上部 1:1 裁切')}</div></div>
      <div class="crop-box"><div class="crop-title">PenGPT 混排上部 · 1:1 原始像素（容器可滚动）</div><div class="crop-scroll">{asset_img('mixed-top-pengpt.png', 'PenGPT 混排上部 1:1 裁切')}</div></div>
      <div class="crop-box"><div class="crop-title">Bimo 混排下部 · 1:1 原始像素（容器可滚动）</div><div class="crop-scroll">{asset_img('mixed-bottom-bimo.png', 'Bimo 混排下部 1:1 裁切')}</div></div>
      <div class="crop-box"><div class="crop-title">PenGPT 混排下部 · 1:1 原始像素（容器可滚动）</div><div class="crop-scroll">{asset_img('mixed-bottom-pengpt.png', 'PenGPT 混排下部 1:1 裁切')}</div></div>
    </div>
  </section>

  <section id="failures">
    <div class="section-head">
      <h2>失败样本（保留原始输入、错误和错渲染）</h2>
      <p>失败比成功更能说明边界。下面区分“原程序拒绝”“静默错渲染”和“作者示例自身带有的限制”，不把三者混为一种。</p>
    </div>
    <div class="failure-grid">
      <article class="failure red">
        <h3>Md2Handwriting：pmatrix 丢括号</h3>
        <p>输入 <code>\\begin&#123;pmatrix&#125; m &amp; 0 \\\\ 0 &amp; M \\end&#123;pmatrix&#125;</code>；上游 render_formula_image 成功返回，但没有 pmatrix 的括号，只输出两行字符 <code>m 0 / 0 M</code>。这是语义错误而非崩溃。</p>
        <div class="figbox">{asset_img('md2-matrix.png', 'Md2Handwriting matrix 失败输出')}</div>
        <p class="small">原始输出 175×183；对照：hfmath 同一输入正确带圆括号，Java PaperFormula 直接拒绝。</p>
      </article>
      <article class="failure orange">
        <h3>Md2Handwriting 作者原例中的 Longrightarrow</h3>
        <p>作者仓库自己的 <code>outputs/1.2_print_001.png</code> 原图局部：输入中的 <code>\\Longrightarrow</code> 被画成字母 <code>Longrightarrow</code>，而不是箭头。这张图来自作者，不是本机合成。</p>
        <div class="figbox">{asset_img('author-md2-1.2-longrightarrow-crop.png', '作者 1.2 中 Longrightarrow 被写成字母的局部')}</div>
        <p class="small">裁切框来自 4960×7016 原始作者页；1:1 原始像素。这证明“命令不支持时静默画字面文本”在作者版本中已经存在，不是本轮 CI 环境引入。</p>
      </article>
      <article class="failure red">
        <h3>hfmath：\\ge、\\max、\\bigl 未映射</h3>
        <p>hfmath 遇到没有符号映射的命令仍返回 SVG，但把命令画成字面字符。统一公式第 9 行的 <code>\\ge</code> 已在结果中暴露；额外探针给出更直接的证据：</p>
        <div class="grid3">
          <figure class="figure"><div class="frame">{asset_img('hfmath-failure-ge-command.svg', 't ge 0 被画成字面字符', '输入 t \\ge 0；输出显示字面 \\ge', 'svgimg')}</div><figcaption class="cap">t \\ge 0</figcaption></figure>
          <figure class="figure"><div class="frame">{asset_img('hfmath-failure-max-command.svg', 'v max 被画成字面字符', '输入 v_{\\max}=A\\omega；输出显示字面 \\max', 'svgimg')}</div><figcaption class="cap">v_&#123;\\max&#125; = A\\omega</figcaption></figure>
          <figure class="figure"><div class="frame">{asset_img('hfmath-failure-bigl-command.svg', 'bigl 被画成字面字符', '输入 \\bigl(x\\bigr)；输出显示字面命令', 'svgimg')}</div><figcaption class="cap">\\bigl(x\\bigr)</figcaption></figure>
        </div>
        <p class="small">同一仓库 HEAD 中，<code>\\left(\\frac&#123;a&#125;&#123;b&#125;\\right)</code> 正常，紧凑矩阵/分段也能正常（较早的 npm 0.0.2 对紧凑矩阵有空格敏感性）；因此“支持环境”不等于“支持全部 LaTeX 命令”。</p>
      </article>
      <article class="failure red">
        <h3>Java PaperFormula：受限解析器拒绝矩阵/分段</h3>
        <p>在 HEAD 的 <code>PaperFormula.java</code> 原样编译、以 96 px 隔离调用；9 条里 7 条成功，以下两条均以 <code>LayoutError</code> 退出：</p>
        <div class="errorbox"><b>matrix</b><code>包含暂不支持的命令，请改用数学符号或拆开公式。</code></div>
        <div class="errorbox" style="margin-top:8px"><b>piecewise</b><code>包含暂不支持的命令，请改用数学符号或拆开公式。</code></div>
        <p class="small">正式流程没有改：这只是从 HEAD 取源码到 <code>target-round13/E/</code> 隔离编译。正式应用仍然使用它原有的有界子集。</p>
      </article>
    </div>
    <article class="card" style="margin-top:14px; border-left:4px solid var(--orange);">
      <h3>未跑候选的故障不是“渲染失败”</h3>
      <p><b>Holograph 的首个阻塞点：</b>缺 XeLaTeX/Pandoc 与未下载约 210 MB 预设数据；不能把它归为“效果失败”。<b>InkWrite/Tex2Hand/math2image：</b>缺 TeX、Poppler、ImageMagick 等工具链，未在本机安装。多个浏览器/桌面候选没有 LICENSE 文件，本轮没有复制、运行或再分发其代码。Bimo 与 PenGPT 的公式能力在 R12 已有明确失败（Bimo 在公式字符处失败；PenGPT 仅支持标准笔画汉字，非汉字跳过），本轮不再把它们当作公式生成器。</p>
    </article>
  </section>

  <section id="baseline">
    <div class="section-head">
      <h2>现有 Java 基线与项目整页参照</h2>
      <p>公式结果见统一公式表；这里给出当前项目的输出口径和 R11 既有整页样张。R11 的输入与本次统一输入不同，只作项目基线参照。</p>
    </div>
    <div class="baseline-layout">
      <figure class="figure">
        <div class="frame">{asset_img('baseline-r11-longcang.png', 'R11 Long Cang 现有整页基线', 'R11 Long Cang 现有整页基线；非本次统一输入')}</div>
        <figcaption class="cap">R11 Long Cang 整页基线，来自既有 <code>target-round11/C/runs/run-005/fonts/long-cang/physics.png</code>。单击放大。</figcaption>
      </figure>
      <div>
        <p>本轮的 Java 基线不来自新引擎：<code>Run-Java-Baseline.py</code> 从 HEAD 读取 <code>desktop/.../PaperFormula.java</code>，在 <code>target-round13/E/run-001/baseline-java/</code> 隔离编译，再以 <code>PaperFormula.Fonts(true)</code> 的笔迹顺序渲染统一公式子集。它保留 <code>PaperFormula</code> 原有的字体回退、分数线、根号和上下标逻辑，没有改正式源码。</p>
        <p>结果：<b>7/9 成功</b>；矩阵和分段函数在 <code>\\begin</code> 处拒绝（见失败样本）。统一表中 Java 的来源注释为“隔离调用，不改正式源码”。8–9 两行的数字/负号/上下标可在其他 7 条中核对：例如 <code>a=-\\omega^2x</code>、<code>T=2\\pi\\sqrt&#123;m/k&#125;</code>、<code>\\int_0^T v(t)dt=\\Delta x</code> 都成功。</p>
        <p>项目现有页面样张中的中文与公式排版（R11 Long Cang）在整页可读性上仍明显优于本轮两条新路线；但它不是 PDF/LaTeX 全量引擎，不解析矩阵/分段等环境。</p>
        <p class="small">{asset_img('baseline-r11-longcang-crop.png', 'R11 局部公式与中文')} <span>上图为 R11 既有局部的 1:1 展示（来自 R12 报告资产），仅作项目基线参照；不是本轮统一输入。</span></p>
      </div>
    </div>
  </section>

  <section id="resources">
    <div class="section-head">
      <h2>资源、输入/输出指纹与复现</h2>
      <p>本页只加载 <code>assets/</code> 下的相对路径资产；无远程脚本、字体或图片。下面的元数据、日志、命令行和 manifest 都能从本机原料复核。</p>
    </div>
    <div class="grid2">
      <article class="card">
        <h3>环境和边界</h3>
        <ul class="clean">
          <li>Windows 11 x64；Intel Core Ultra 7 155H（16 核/22 线程）、31.5 GB RAM、无 NVIDIA GPU；C 盘安装后约 27.18 GB 可用。</li>
          <li>Python 3.13.5；Node v26.15.0；Java 25.0.1；Edge 159.0.4402.78。XeLaTeX、Pandoc、ImageMagick、Poppler 均缺失。</li>
          <li>隔离目录 <code>target-round13/E/run-001/</code>；小型 Python 依赖 <code>pydeps/</code>（Pillow 10.4.0、handright 8.2.0）7.13 MiB；没有系统级安装。</li>
          <li>仅公开仓库、公开 npm 包、合成文本和用户保留的 Bimo/PenGPT 研究权重；未训练、未付费、未上传、未读真实作业/账号/聊天/个人笔迹，未改正式渲染器/POM/公共接口。</li>
          <li>本轮没有下载大模型或大体积数据；Holograph 的 210 MB 数据与 TeX 安装未执行，留待集中批准。</li>
        </ul>
        <p class="small" style="margin-top:10px">上游测试口径：hfmath 的 <code>tools/run_tests.js</code> 是输出 SVG/PDF 调试图的脚本，没有断言型测试；Md2Handwriting 未提供专门自动化测试套件，以作者 sample.md 和 outputs 为样例；Holograph 有 tests/，但因缺依赖未运行。本轮测试证据以统一 9 式、26 个作者样例、作者 sample.md、Java 隔离调用和失败探针为准。</p>
      </article>
      <article class="card">
        <h3>策略与原料</h3>
        <dl class="kv">
          <dt>统一输入</dt><dd><code>tools/p0/formula-r13/inputs/unified-formulas.json</code><br><span class="hash">{esc(digest(ROOT / 'tools/p0/formula-r13/inputs/unified-formulas.json'))}</span></dd>
          <dt>混排中文</dt><dd><code>tools/p0/formula-r13/inputs/mixed-note.txt</code><br><span class="hash">{esc(digest(ROOT / 'tools/p0/formula-r13/inputs/mixed-note.txt'))}</span></dd>
          <dt>Md2 页输入</dt><dd><code>tools/p0/formula-r13/inputs/unified-sheet.md</code><br><span class="hash">{esc(digest(ROOT / 'tools/p0/formula-r13/inputs/unified-sheet.md'))}</span></dd>
          <dt>hfmath 源文件</dt><dd><code>source/hfmath-repo/dist/hfmath.js</code>；仓库 HEAD <code>7a34aa2c1bfe9bff8578f1ba5ef1162adf4a0d15</code>；<span class="hash">{esc(HF_MAIN['packageSha256'])}</span></dd>
          <dt>Md2 源码</dt><dd>PlyusWang/Md2Handwriting <code>d6a2260e494faa0d9f9d00eef690ac4268c7e5a0</code></dd>
          <dt>Java 源码</dt><dd>HEAD 的 <code>PaperFormula.java</code> SHA-256 <span class="hash">{esc(JAVA['sourceSha256'])}</span></dd>
          <dt>资产清单</dt><dd><a href="assets-manifest.json"><code>assets-manifest.json</code></a>：{len(MANIFEST)} 个文件；SHA-256 <span class="hash">{esc(manifest_sha)}</span></dd>
        </dl>
        <p class="small" style="margin-top:10px">完整 Bimo/PenGPT 权重/来源和 R12 指纹见研究稿与工具 README；本轮只复用已在本机获准保留的研究权重，未外推到商业或分发。</p>
      </article>
    </div>
    <div class="table-wrap" style="margin-top:14px">
      <table>
        <thead><tr><th>本机运行</th><th>命令/入口</th><th>墙钟</th><th>峰值 RSS</th><th>结果</th></tr></thead>
        <tbody>
          <tr><td>hfmath 统一 9 式</td><td><code>node tools/p0/formula-r13/Run-Hfmath.cjs</code></td><td>0.250 s</td><td>65.0 MiB</td><td>9/9 SVG；第 9 式 \\ge 字面</td></tr>
          <tr><td>hfmath 作者样例 26 个</td><td><code>Reproduce-Hfmath-Samples.cjs</code></td><td>2.005 s</td><td>87.0 MiB</td><td>仓库 HEAD 26/26；npm 25/26</td></tr>
          <tr><td>Md2 默认字体统一 9 式</td><td><code>Render-Md2Handwriting.py --base-size 96</code></td><td>2.814 s</td><td>107.4 MiB</td><td>9/9 返回；matrix 丢括号</td></tr>
          <tr><td>Md2 系统字体回退 9 式</td><td>同上 + <code>--font segoepr.ttf --no-math-font</code></td><td>3.419 s</td><td>86.8 MiB</td><td>9/9 返回；matrix 仍丢括号</td></tr>
          <tr><td>Md2 作者 sample.md CLI</td><td><code>handwriting_app.py --no-gui --mode print --export-scale 2</code></td><td>4.429 s</td><td>315.5 MiB</td><td>1 页 2480×3508</td></tr>
          <tr><td>Md2 统一整页 CLI</td><td>同上 + 统一 formulas Markdown</td><td>2.189 s</td><td>206.1 MiB</td><td>1 页；内容见缩略图</td></tr>
          <tr><td>Java PaperFormula 隔离</td><td><code>python Run-Java-Baseline.py --size 96</code></td><td>6.562 s</td><td>193.7 MiB</td><td>7/9；matrix/piecewise 拒绝</td></tr>
          <tr><td>Bimo 中文 5 行</td><td>官方 Bimo CLI + R12 保留权重</td><td>26.013 s</td><td>314.8 MiB</td><td>1400×1800 SVG；第 4 行额外红笔迹</td></tr>
          <tr><td>PenGPT 中文 5 行</td><td><code>Render-PenGPT-Lines.py</code> + R12 checkpoint</td><td>65.608 s</td><td>338.1 MiB</td><td>5 行；每字单独生成</td></tr>
        </tbody>
      </table>
    </div>
    <details open>
      <summary>复现命令（摘要；完整参数和固定路径见工具 README）</summary>
      <div>
        {command_block("git -C D:/codes/SilentCampus rev-parse HEAD\n# 必须是 09a5c5c36ce5317851c08452d9aae33f73bfbe0b；STATE=RUNNING")}
        {command_block("node tools/p0/formula-r13/Run-Hfmath.cjs\nnode tools/p0/formula-r13/Reproduce-Hfmath-Samples.cjs\nnode tools/p0/formula-r13/Reproduce-Hfmath-Samples.cjs --package target-round13/E/run-001/source/hfmath-npm/package/dist/hfmath.js --out target-round13/E/run-001/outputs/hfmath-author-repro-npm --label 'hfmath npm 0.0.2 tarball'")}
        {command_block("target-round12/E/venv/Scripts/python.exe -m pip install --no-cache-dir --target target-round13/E/run-001/pydeps Pillow==10.4.0 handright==8.2.0\ntarget-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Render-Md2Handwriting.py --base-size 96 --seed 0\ntarget-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Run-Java-Baseline.py --size 96")}
        {command_block("target-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Render-PenGPT-Lines.py --seed 0 --temperature 0.7\ntarget-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Compose-Mixed-Page.py\ntarget-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Prepare-Report-Assets.py\ntarget-round12/E/venv/Scripts/python.exe tools/p0/formula-r13/Build-Report.py")}
      </div>
    </details>
    <details>
      <summary>关键输出指纹与日志索引</summary>
      <div>
        <ul class="clean small">
          <li>hfmath 作者样例：<a href="../outputs/hfmath-author-repro/meta.json"><code>outputs/hfmath-author-repro/meta.json</code></a>（仓库 HEAD 26/26）；<a href="../outputs/hfmath-author-repro-npm/meta.json"><code>outputs/hfmath-author-repro-npm/meta.json</code></a>（npm 25/26，只有 025.svg 不同）。</li>
          <li>Md2 元数据：<a href="../outputs/md2handwriting/meta.json"><code>outputs/md2handwriting/meta.json</code></a>、<a href="../outputs/md2handwriting/meta_system.json"><code>meta_system.json</code></a>；Java 元数据：<a href="../outputs/java-baseline/meta.json"><code>outputs/java-baseline/meta.json</code></a>。</li>
          <li>混排布局：<a href="../outputs/mixed/meta.json"><code>outputs/mixed/meta.json</code></a>；PenGPT：<a href="../outputs/pengpt/meta.json"><code>outputs/pengpt/meta.json</code></a>；Bimo：<a href="../outputs/bimo/mixed-note.json"><code>outputs/bimo/mixed-note.json</code></a>。</li>
          <li>实测日志：<code>../logs/measure-*.json</code> 及本页底部资源表所列入口；源仓库和权重固定在 <code>target-round13/E/run-001/source/</code> 与 <code>target-round12/E/runs/run-001/weights/</code>。</li>
        </ul>
      </div>
    </details>
  </section>

  <section id="decision">
    <div class="section-head">
      <h2>选型与下一步</h2>
      <p>这是独立研究线的结论，不是正式接入决定。正式渲染器、POM 和公共接口保持不动。</p>
    </div>
    <div class="grid2">
      <article class="card">
        <h3>推荐排序（仅就本轮证据）</h3>
        <ol class="clean">
          <li><b>真实手写公式优先：</b>Holograph 最接近目标，但必须下一轮先解决 XeLaTeX/公式排版依赖、210 MB 预设数据和非商业数据/AGPL 边界。本轮没有运行证据，不排名其效果。</li>
          <li><b>可用性优先：</b>hfmath 0.0.2 固定仓库 HEAD，稳定、矢量、无依赖、结构覆盖强；但它不是手写模型，且不支持全部 LaTeX 命令。可作为“结构正确性基线/回退”，不要包装成手写生成器。</li>
          <li><b>手写风格优先：</b>Md2Handwriting 是唯一跑通的直接手写风格方案，但代码 MIT 与字体许可不清并存，pmatrix 语义缺失、积分/嵌套分数虽可辨但拥挤。需要换许可清晰字体、补 LaTeX 语义测试后才适合产品评估。</li>
          <li><b>产品公式主线：</b>继续保留现有 PaperFormula 作为正确性基线；若要接入任何新引擎，只能作为独立实验层，先做宏/环境白名单与失败显式化，不能直接替换正式渲染器。</li>
        </ol>
      </article>
      <article class="card">
        <h3>最少下一步</h3>
        <ul class="clean">
          <li>如需跑 Holograph：向用户集中申请（1）本地非系统级 TeX 发行版与约 210 MB 预设数据下载，（2）接受 CC BY-NC-SA 4.0 预设数据与 PyMuPDF AGPL-3.0 的运行边界；然后复现其最小 LaTeX 样例，不是直接下载 210 MB 后跳过验证。</li>
          <li>如不安装 TeX：优先对 Md2Handwriting 做两件小事：用许可清晰的字体重建数学/拉丁字形，修补 pmatrix 圆括号和未知命令显式失败；用同一 9 条输入重测。</li>
          <li>中文混排：Bimo 仍是较可读的汉字候选；PenGPT 更适合作为单字/短片段风格库。任何混排都应在 HTML/版面层明确“公式是插入层”，并继续保留 Bimo/PenGPT 研究权重不商用的限制。</li>
          <li>下一轮验收条件：同一 9 条输入 + 新一条真实物理笔记；输出原图与失败日志；至少一份可再分发许可的字体/代码组合；或明确决定只保留 Java 基线与 hfmath 结构回退。</li>
        </ul>
      </article>
    </div>
    <div class="callout green" style="margin-top:14px">
      <p><b>{STATUS} 的含义：</b>本轮 E 线独立调研、两条不同方案实跑、统一公式/JAVA 基线/两种汉字混排和失败记录已交付。Holograph 未跑和 Md2 字体许可未清是本轮明确限制；它们不改变本轮已完成研究交付的状态，但阻止任何“可直接产品接入”的说法。</p>
    </div>
    <p class="small">{docs_links} · {manifest_note}</p>
  </section>
</main>
<footer>
  <div class="wrap">
    <div>QuietCampus · 第十三轮 DPSK E · 生成于 {esc(GENERATED)} · {STATUS}</div>
    <div>离线单文件 HTML + 本地 assets；作者原例、本机运行、Java 基线与外部拼排分别标注。</div>
  </div>
</footer>
<dialog id="lightbox" aria-label="原图查看器">
  <div class="lb-head">
    <div class="lb-title" id="lb-title">原图</div>
    <div class="lb-tools">
      <button id="lb-out" title="缩小">−</button>
      <button id="lb-in" title="放大">+</button>
      <button id="lb-fit">适合窗口</button>
      <button id="lb-actual">1:1</button>
      <button id="lb-open">新窗口</button>
      <button id="lb-close" class="primary">关闭</button>
    </div>
  </div>
  <div id="lb-stage"><img id="lb-img" alt=""></div>
</dialog>
<script>{JS}</script>
</body>
</html>
"""
    (REPORT / "index.html").write_text(page, encoding="utf-8", newline="\n")
    print(f"wrote {REPORT / 'index.html'} bytes={len(page.encode('utf-8'))} formulas={len(FORMULAS)}")


if __name__ == "__main__":
    main()
