"""Build the offline preview: blind A/B/C selection, reveal, details and metrics."""

import hashlib
import html
import json
import random
import shutil
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
RUN = ROOT / "target-round14/C/run-001"
PAGES = RUN / "pages"
PREVIEW = RUN / "preview"


def sha256(path):
    digest = hashlib.sha256()
    with Path(path).open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest().upper()


def esc(value):
    return html.escape(str(value), quote=True)


def main():
    started = time.perf_counter()
    params = json.loads((RUN / "params.json").read_text(encoding="utf-8"))
    metrics = json.loads((RUN / "metrics.json").read_text(encoding="utf-8"))
    note_meta = json.loads((RUN / "pengpt/meta.json").read_text(encoding="utf-8"))
    styles_meta = json.loads((RUN / "pengpt/styles-meta.json").read_text(encoding="utf-8"))
    formula_metas = {
        name: json.loads((RUN / "formulas" / name / "meta.json").read_text(encoding="utf-8"))
        for name in ["original", "coordA", "coordB"]
    }
    note_text = (ROOT / "tools/p0/pen-mix-r14/inputs/mixed-note.txt").read_text(encoding="utf-8").strip()
    formulas = json.loads((ROOT / "tools/p0/pen-mix-r14/inputs/unified-formulas.json").read_text(encoding="utf-8"))
    variant_ids = ["original", "coordA", "coordB"]
    rng = random.Random(20261231)
    shuffled = variant_ids[:]
    rng.shuffle(shuffled)
    mapping = {"A": shuffled[0], "B": shuffled[1], "C": shuffled[2]}
    labels = {variant["id"]: variant["label"] for variant in params["variants"]}
    PREVIEW.mkdir(parents=True, exist_ok=True)
    assets = PREVIEW / "assets"
    assets.mkdir(exist_ok=True)
    for letter, variant_id in mapping.items():
        shutil.copyfile(PAGES / f"{variant_id}.png", assets / f"blind-{letter}-full.png")
        for detail in metrics["variants"][variant_id]["details"]:
            detail_id = detail["id"]
            for suffix in ["1x", "2x"]:
                source = PAGES / "details" / f"{variant_id}-{detail_id}-{suffix}.png"
                shutil.copyfile(source, assets / f"blind-{letter}-{detail_id}-{suffix}.png")
    (PREVIEW / "blind-key.json").write_text(json.dumps({
        "mapping": mapping,
        "labels": labels,
        "note": "盲选是本地自觉盲选；映射仍存放在本页脚本与本文件中，不是受控盲法实验。",
    }, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    shutil.copyfile(RUN / "params.json", PREVIEW / "params.json")
    shutil.copyfile(RUN / "metrics.json", PREVIEW / "metrics.json")
    main_formulas = [item for item in formulas if item["id"] in ["x-of-t", "v-max", "amplitude", "acceleration", "period"]]
    stress_formulas = [item for item in formulas if item["id"] in ["nested-fraction", "definite-integral", "matrix", "piecewise"]]
    detail_labels = {detail["id"]: detail["label"] for detail in params["details"]}

    cards = []
    for letter in "ABC":
        cards.append(f"""
        <article class="card">
          <h3>匿名方案 {letter}</h3>
          <a href="assets/blind-{letter}-full.png" title="打开 {letter} 整页原图">
            <img src="assets/blind-{letter}-full.png" alt="匿名方案 {letter} 整页" loading="lazy">
          </a>
          <p class="small">1500 × 1714 整页 · 同稿同画布 · 点击图打开原图</p>
          <button type="button" class="choice" data-choice="{letter}">我选 {letter}</button>
        </article>""")

    detail_tables = []
    for detail_index, detail in enumerate(params["details"], 1):
        detail_id = detail["id"]
        box = detail["box"]
        block = [f"<h3>细节 {detail_index}：{esc(detail['label'])}</h3>",
                 f"<p class=\"small\">三个匿名方案共用裁切框 x={box[0]}, y={box[1]}, x₂={box[2]}, y₂={box[3]}；1× 原像素显示，点击打开 2× 局部。</p>",
                 "<div class=\"grid3\">"]
        for letter in "ABC":
            block.append(f"""
            <figure>
              <a href="assets/blind-{letter}-{detail_id}-2x.png" title="打开 {letter} 细节 2×"><img src="assets/blind-{letter}-{detail_id}-1x.png" alt="匿名方案 {letter} 细节 {detail_index} 1×" loading="lazy"></a>
              <figcaption>方案 {letter} · 1×（点击看 2×）</figcaption>
            </figure>""")
        block.append("</div>")
        detail_tables.append("".join(block))

    mapping_rows = "\n".join(
        f"<tr><th>{letter}</th><td>{esc(labels[mapping[letter]])}</td></tr>" for letter in "ABC"
    )
    variant_headers = "".join(f"<th>{esc(labels[vid])}</th>" for vid in variant_ids)
    param_rows = []
    def param_row(name, values):
        cells = "".join(f"<td>{esc(value)}</td>" for value in values)
        param_rows.append(f"<tr><th>{esc(name)}</th>{cells}</tr>")
    param_row("汉字轨迹与线宽", [f"原图，线宽 {params['variants'][0]['zhWeight']:.2f}",
                               f"同一原图，线宽 {params['variants'][1]['zhWeight']:.2f}（仅缩放/着色）",
                               f"同一轨迹重绘，线宽 {params['variants'][2]['zhWeight']:.2f}"])
    param_row("汉字最终缩放", [f"{v['zhScale']:.2f}" for v in params["variants"]])
    param_row("公式 RenderSettings（scale / stroke / math bold / opacity）",
              [" / ".join(str(v["formulaSettings"][key]) for key in ["formula_scale", "formula_stroke_width", "math_symbol_bold_strength", "formula_opacity"]) for v in params["variants"]])
    param_row("墨色（汉字 / 公式）", ["原样 #000000 / #12100E", "#26394A / #26394A", "#1B1A18 / #1B1A18"])
    param_row("公式水平缩进（px）", [str(v["formulaIndent"]) for v in params["variants"]])
    param_row("公式垂直偏移（px，负为上）", [f"{v['formulaOffsetY']:+d}" for v in params["variants"]])
    param_row("汉字垂直偏移（px）", [f"{v['zhOffsetY']:+d}" for v in params["variants"]])
    param_row("画布 / 背景", ["1500 × 1714 / #faf9f3"] * 3)
    param_row("行高 / 行间隙 / 行距", [f"{params['page']['rowHeight']} / {params['page']['gap']} / {params['page']['rowPitch']}"] * 3)
    param_row("正文行序", ["五行中文依序：1、2、3 → 前四式 → 4 → 周期式 → 5"] * 3)

    aggregate_rows = []
    for name, key in [("汉字五行", "zh"), ("主样五式", "formulaMain")]:
        cells = []
        for vid in variant_ids:
            data = metrics["variants"][vid][key]
            cells.append(f"<td>{data['medianPx']:.2f}<br><span class='muted'>{data['meanPx']:.2f} / {data['p90Px']:.2f}</span></td>")
        aggregate_rows.append(f"<tr><th>{name}</th>{''.join(cells)}</tr>")

    component_ids = ["zh-1", "zh-2", "zh-3", "zh-4", "zh-5", "x-of-t", "v-max", "amplitude", "acceleration", "period"]
    component_rows = []
    for component in component_ids:
        cells = []
        for vid in variant_ids:
            row = next(item for item in metrics["variants"][vid]["rows"] if item["id"] == component)
            cells.append(f"<td>{row['width']['medianPx']:.2f} / {row['placed'][3]} / {row['centerOffsetY']:+.1f}</td>")
        component_rows.append(f"<tr><th>{esc(component)}</th>{''.join(cells)}</tr>")
    labelled_links = []
    for variant in params["variants"]:
        vid = variant["id"]
        links = [f"<a href='../pages/{vid}.png'>整页 PNG</a>"]
        for detail in metrics["variants"][vid]["details"]:
            links.append(f"<a href='../pages/details/{vid}-{detail['id']}-2x.png'>{esc(detail['label'])} 2×</a>")
        labelled_links.append(f"<li><strong>{esc(variant['label'])}</strong>：{' · '.join(links)} · <span class='hash'>{metrics['variants'][vid]['pageSha256']}</span></li>")
    stress_figures = []
    for variant in params["variants"]:
        vid = variant["id"]
        stress_figures.append(f"""
        <figure>
          <a href="../pages/stress-{vid}.png"><img src="../pages/stress-{vid}.png" alt="{esc(variant['label'])} 压力公式" loading="lazy"></a>
          <figcaption>{esc(variant['label'])}</figcaption>
        </figure>""")

    note_items = "".join(f"<li>{esc(line)}</li>" for line in note_text.splitlines())
    formula_items = "".join(f"<li><code>{esc(item['id'])}</code>：<code>{esc(item['latex'])}</code></li>" for item in main_formulas)
    stress_items = "".join(f"<li><code>{esc(item['id'])}</code>：<code>{esc(item['latex'])}</code></li>" for item in stress_formulas)
    model_load = note_meta["modelLoadSeconds"]
    total_model = note_meta["totalWallSeconds"]
    formula_time = " / ".join(f"{name} {formula_metas[name]['totalWallSeconds']:.3f}s" for name in ["original", "coordA", "coordB"])
    blind_key = json.dumps(mapping, ensure_ascii=False)
    labels_json = json.dumps(labels, ensure_ascii=False)
    page = f"""<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>PenGPT × Md2Handwriting · 同笔迹协调样张</title>
<style>
:root {{ color-scheme: light; --ink:#1f2933; --muted:#5f6b76; --line:#d8d2c4; --paper:#faf9f3; --accent:#2c536f; }}
* {{ box-sizing: border-box; }}
body {{ margin:0; background:#f2f0e9; color:var(--ink); font-family:"Segoe UI","Microsoft YaHei",system-ui,sans-serif; line-height:1.6; }}
main {{ max-width:1500px; margin:0 auto; padding:28px 28px 80px; }}
header {{ background:var(--paper); border-bottom:1px solid var(--line); padding:26px 28px; }}
header .inner {{ max-width:1500px; margin:0 auto; }}
h1 {{ margin:0 0 6px; font-size:28px; letter-spacing:.02em; }}
h2 {{ margin-top:38px; border-bottom:1px solid var(--line); padding-bottom:8px; }}
h3 {{ margin:24px 0 8px; }}
h4 {{ margin:18px 0 6px; }}
.sub {{ margin:0; color:var(--muted); }}
.small, .muted {{ color:var(--muted); font-size:13px; }}
.note {{ background:#fff7df; border-left:4px solid #c49a3a; padding:10px 14px; }}
section {{ background:var(--paper); border:1px solid var(--line); border-radius:8px; padding:4px 22px 24px; margin-top:22px; }}
section#blind {{ background:#fff; }}
.cards {{ display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:18px; }}
.card {{ border:1px solid var(--line); padding:12px; background:var(--paper); border-radius:6px; }}
.card img {{ width:100%; height:auto; display:block; background:var(--paper); border:1px solid #e6e1d5; }}
.grid3 {{ display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:18px; align-items:start; }}
figure {{ margin:0; }}
figure img {{ width:100%; height:auto; display:block; border:1px solid #e0dacd; background:var(--paper); }}
figcaption {{ font-size:13px; color:var(--muted); margin-top:4px; }}
button {{ font:inherit; cursor:pointer; border:1px solid #33495b; border-radius:4px; padding:8px 14px; background:#fff; color:#223344; }}
button:hover {{ background:#eef3f7; }}
button.selected {{ background:#2c536f; color:white; border-color:#2c536f; }}
button.reveal {{ background:#1f3445; color:white; border-color:#1f3445; }}
table {{ border-collapse:collapse; width:100%; margin:10px 0 14px; font-size:14px; background:#fffdf8; }}
th, td {{ border:1px solid var(--line); padding:7px 9px; vertical-align:top; text-align:left; }}
th {{ background:#f0ece1; font-weight:600; }}
code {{ background:#eee9dd; padding:1px 4px; border-radius:3px; font-size:.92em; }}
details {{ margin-top:12px; }}
summary {{ cursor:pointer; color:var(--accent); }}
.status {{ margin:12px 0; color:var(--muted); }}
.reveal {{ margin-top:28px; border-top:2px solid var(--line); }}
.hash {{ font-family:Consolas,monospace; font-size:12px; color:var(--muted); }}
.pill {{ display:inline-block; background:#eef3f7; border-radius:99px; padding:1px 8px; font-size:12px; color:#29485d; }}
@media (max-width:1000px) {{ .cards,.grid3 {{ grid-template-columns:1fr; }} main {{ padding:16px; }} }}
</style>
</head>
<body>
<header><div class="inner">
  <h1>PenGPT × Md2Handwriting · 同笔迹协调样张</h1>
  <p class="sub">第十四轮 C 线 · 固定合成物理笔记 · 1500 × 1714 画布 · 全部本机生成、离线展示</p>
</div></header>
<main>
<section id="about">
  <h2>先读这页</h2>
  <p>三张页面共用<b>同一组 PenGPT 汉字轨迹</b>（同一五行合成物理笔记，{note_meta['allChars'].__len__()} 字次、{note_meta['uniqueChars']} 个不同汉字）、<b>同一组 Md2Handwriting 公式输入</b>与画布、行序。每一行汉字和公式是<strong>外部拼排</strong>，不是任一模型的原生整页；本实验比较的是如何让同一组笔迹在同一页上更像同一支笔的墨色、字重、字号与基线。</p>
  <ol>
    <li>先看匿名 A/B/C 的整页与同尺度细节，按自己的目检偏好选择；</li>
    <li>点击“揭晓映射与参数”后，才显示哪一页是原样、哪两页是协调方案，以及全部参数、实测指标和四式压力对照。</li>
  </ol>
  <p class="note">这是本机页面上的自觉盲选：映射藏在本页脚本与 <a href="blind-key.json">blind-key.json</a> 中，不做受控实验防作弊。审美结论留给本人；本页不作正确率、成本或模型能力评价。</p>
  <details>
    <summary>固定输入（合成文本，不含真实作业/账号/个人笔迹）</summary>
    <p><b>中文五行：</b></p><ol>{note_items}</ol>
    <p><b>主样公式（统一九式中的前五式）：</b></p><ul>{formula_items}</ul>
    <p class="small">固定 seed 0、温度 0.7、CPU；PenGPT-Chinese 5.2M（现有本机研究权重）；Md2Handwriting 固定提交与现有本机字体/依赖。</p>
  </details>
</section>

<section id="blind">
  <h2>盲选 A / B / C</h2>
  <p>三页完全同画布、同输入、同汉字轨迹来源；其中一页为<strong>原样</strong>，另两页是<strong>协调方案</strong>。下列标签不透露对应关系。</p>
  <div class="cards">{''.join(cards)}</div>
  <p id="choice-status" class="status">尚未选择。看完整页与细节后，可点击上面的“我选”。</p>
  {''.join(detail_tables)}
  <p class="small">整页与细节均可点击打开原始 PNG；细节 2× 文件是同一裁切框的 LANCZOS 2 倍放大，只用于观察，不替代原像素判断。</p>
  <button type="button" id="reveal-button" class="reveal">揭晓映射与参数</button>
</section>

<section id="reveal" class="reveal" hidden>
  <h2>揭晓：A/B/C 对应与参数</h2>
  <p id="reveal-choice" class="note">尚未揭晓。</p>
  <table><thead><tr><th>匿名标签</th><th>真实方案</th></tr></thead><tbody>{mapping_rows}</tbody></table>

  <h3>协调参数</h3>
  <table><thead><tr><th>项目</th>{variant_headers}</tr></thead><tbody>{''.join(param_rows)}</tbody></table>
  <p class="small">汉字：原样使用模型脚本输出的原始行图；协调方案只缩放/着色，或从同一 <code>trajectories.npz</code> 以不同 matplotlib 线宽重绘，不重新调用模型、不改变轨迹。公式：三档均用 Md2Handwriting 自己的 <code>render_formula_image</code> 以同一公式输入、相同 seed 与 base size 生成，仅 RenderSettings 与最终着色/布局不同；属于原模型输出，不是手工描字。页面拼接、缩放、着色与空白是外部后处理。</p>

  <h3>实测笔宽与字号代理（最终页像素）</h3>
  <p>测量法：对最终落版层（alpha compositing 前）取 RGBA alpha ≥ 128，计算欧氏距离变换，在 3×3 局部极大脊线处取 <code>2×EDT</code> 作为笔宽代理。每格格式为 <code>中位 / 均值 / p90</code>（px），样本为脊线像素点；阈值和重采样带来约 ±0.5–1 px 的测量误差，不是物理笔压笔宽。字号用各行墨迹包围盒高度（px）代理；基线用图像包围盒中心相对固定行框中线的偏移（px，负为上）记录。</p>
  <table><thead><tr><th>组别</th>{variant_headers}</tr></thead><tbody>{''.join(aggregate_rows)}</tbody></table>
  <table><thead><tr><th>组件（中位笔宽 / 墨迹高度 / 中心偏移）</th>{variant_headers}</tr></thead><tbody>{''.join(component_rows)}</tbody></table>
  <p class="small">主样公式中 <code>period</code> 的细结构线（根号横线、分数线）会拉低其中位笔宽；汉字/公式分组各含 5 行。完整逐行放置坐标、源文件哈希、字号与采样数在 <a href="metrics.json">metrics.json</a> 与 <a href="params.json">params.json</a>。</p>

  <h3>整页、局部与数据入口</h3>
  <ul>{''.join(labelled_links)}</ul>
  <p class="small">盲选映射文件：<a href="blind-key.json">blind-key.json</a>；参数：<a href="params.json">params.json</a>；测量：<a href="metrics.json">metrics.json</a>。</p>

  <h3>其余四式压力对照（不进入盲选主页面）</h3>
  <p>完整统一九式中余下四式仍使用同一 Md2Handwriting 输入与相同设置档，只作结构压力对照：</p>
  <ul>{stress_items}</ul>
  <div class="grid3">{''.join(stress_figures)}</div>
  <p class="small">观察：<code>matrix</code> 的圆括号在该渲染器里本来就缺失；<code>piecewise</code> 的花括号、行与比较符号可读，但负号/等号间距偏紧。三档均保留原渲染器行为，没有手工补线或改写公式；不能把这些压力样本说成已修复。</p>

  <h3>环境、时间与边界</h3>
  <ul>
    <li><b>汉字：</b>PenGPT-Chinese 5.2M，CPU，seed 0、温度 0.7；冷启动进程一次，{note_meta['allChars'].__len__()} 字次 / {note_meta['uniqueChars']} 个唯一汉字；模型加载 {model_load:.3f}s，整脚本墙钟 {total_model:.3f}s（含模型加载、逐行生成/调用方排版、PNG 写入）。</li>
    <li><b>公式：</b>Md2Handwriting 三档各自新进程，same input / seed / base 96；原样 / 协调甲 / 协调乙墙钟 {formula_time}（各含库与字体加载及 PNG 写入）；九式均返回图像，矩阵缺括号为既有行为。</li>
    <li><b>样式与落版：</b>轨迹样式重绘 {styles_meta['totalWallSeconds']:.3f}s；页面拼排与裁切 {params['timings']['composeWallSeconds']:.3f}s。均在本次运行目录内，不含任何真实模型服务、下载或系统安装。</li>
    <li><b>边界：</b>固定五行合成物理文本、seed/温度、1500×1714 画布；只验证本机当前 PenGPT/Md2Handwriting 资产。未做 OCR、DTW、智能评分、用户问卷、真实作业、真实账号或正式渲染器接入。权重与字体的研究/非商业边界沿用上轮记录；生成的页面不是模型原生混排。</li>
  </ul>
</section>
<noscript><p>此页需要 JavaScript 显示揭晓区；可直接打开 <a href="blind-key.json">blind-key.json</a>、<a href="params.json">params.json</a> 和 <a href="metrics.json">metrics.json</a>。</p></noscript>
</main>
<script>
const BLIND = {blind_key};
const LABELS = {labels_json};
let chosen = null;
document.querySelectorAll('button.choice').forEach(btn => {{
  btn.addEventListener('click', () => {{
    chosen = btn.dataset.choice;
    document.querySelectorAll('button.choice').forEach(b => b.classList.toggle('selected', b === btn));
    document.getElementById('choice-status').textContent = '你的选择：匿名方案 ' + chosen + '（尚未揭晓）。';
  }});
}});
document.getElementById('reveal-button').addEventListener('click', () => {{
  const section = document.getElementById('reveal');
  section.hidden = false;
  const message = chosen
    ? '你选择了匿名方案 ' + chosen + '，对应真实方案：' + LABELS[BLIND[chosen]] + '。'
    : '你还没有选择；下面是全部映射。';
  document.getElementById('reveal-choice').textContent = message;
  section.scrollIntoView({{behavior:'smooth', block:'start'}});
}});
</script>
</body>
</html>
"""
    target = PREVIEW / "index.html"
    target.write_text(page, encoding="utf-8")
    build_meta = {
        "mapping": mapping,
        "htmlSha256": sha256(target),
        "buildWallSeconds": round(time.perf_counter() - started, 3),
        "blindAssets": sorted(file.name for file in assets.glob("*.png")),
        "buildOnly": "static HTML and local asset copies; no browser or network request was made",
    }
    (PREVIEW / "build-meta.json").write_text(json.dumps(build_meta, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"mapping={mapping} html={target} buildWallSeconds={build_meta['buildWallSeconds']} blindAssets={len(build_meta['blindAssets'])}")


if __name__ == "__main__":
    main()
