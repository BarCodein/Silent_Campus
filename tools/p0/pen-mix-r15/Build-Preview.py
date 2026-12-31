"""Build an offline, local-only HTML overview for the round-fifteen C export."""

import argparse
import hashlib
import html
import json
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / "target-round15/C/run-001/export"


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
    parser = argparse.ArgumentParser()
    parser.add_argument("--export-dir", type=Path, default=OUT)
    args = parser.parse_args()
    out = args.export_dir.resolve()
    manifest = json.loads((out / "manifest.json").read_text(encoding="utf-8"))
    metrics = json.loads((out / "metrics.json").read_text(encoding="utf-8"))
    preview = out / "preview"
    preview.mkdir(parents=True, exist_ok=True)
    target = preview / "index.html"
    provenance = manifest["provenance"]
    style = provenance["style"]
    formula_render = provenance["formulaRender"]
    glyphs = provenance["glyphs"]
    matrix_fix = formula_render["matrixRepair"]

    inventory_rows = []
    for page in manifest["pages"]:
        for row in page["records"]:
            content = (esc(row["text"]) if row["kind"] == "zh"
                       else f"<code>{esc(row['latex'])}</code>")
            role = {"title": "标题", "section": "分节", "body": "正文", "formula": "公式"}[row["role"]]
            flags = []
            if row.get("postprocess"):
                flags.append("导出层补外围括号")
            if row["fallback"] != "none":
                flags.append("回退：" + row["fallback"])
            if row["clipped"]:
                flags.append("裁切")
            flag_text = "；".join(flags) if flags else "无"
            inventory_rows.append(
                "<tr>"
                f"<td>{row['order']}</td><td>{row['page']}</td>"
                f"<td>{esc(row['id'])}<br><span class=\"muted\">{role}</span></td>"
                f"<td class=\"content\">{content}</td>"
                f"<td class=\"muted\">{esc(Path(row['source']).name)}</td>"
                f"<td>{row['scale']:.3f}</td>"
                f"<td>{row['placed'][0]}, {row['placed'][1]}<br>"
                f"{row['placed'][2]} × {row['placed'][3]}</td>"
                f"<td>{row['width']['medianPx']} px</td>"
                f"<td>{row['centerOffsetY']}</td><td>{flag_text}</td>"
                "</tr>")

    gallery = []
    formula_titles = {row["id"]: row.get("title", "") for page in manifest["pages"]
                      for row in page["records"] if row["kind"] == "formula"}
    formula_latex = {row["id"]: row["latex"] for page in manifest["pages"]
                     for row in page["records"] if row["kind"] == "formula"}
    for formula_id in manifest["inventory"]["formulaIds"]:
        title = formula_titles.get(formula_id, "")
        latex = formula_latex.get(formula_id, "")
        note = ""
        extra = ""
        if formula_id == "matrix":
            note = ("<p class=\"warn\">上游 Md2Handwriting <code>pmatrix</code> 原始输出只有两行矩阵元素、"
                    "无外围括号；本线导出层按同一墨色补绘高括号，矩阵元素本身未改。下方并列给出上游原样与最终成稿。</p>")
            extra = (
                "<div class=\"compare\">"
                "<figure><img src=\"../zoom/matrix-upstream-2x.png\" alt=\"上游矩阵原样\">"
                "<figcaption>上游原样（无括号）· 2×</figcaption></figure>"
                "<figure><img src=\"../zoom/matrix-2x.png\" alt=\"最终矩阵\">"
                "<figcaption>最终成稿（导出层补括号）· 2×</figcaption></figure>"
                "</div>")
        else:
            extra = (
                f"<figure><img src=\"../zoom/{formula_id}-2x.png\" alt=\"{esc(formula_id)} 2倍放大\">"
                f"<figcaption>{esc(formula_id)} · 2× 局部放大（最终页）</figcaption></figure>")
        gallery.append(
            "<article class=\"formula-card\">"
            f"<h3>{esc(formula_id)} <span class=\"muted\">{esc(title)}</span></h3>"
            f"<p class=\"latex\">{esc(latex)}</p>{note}{extra}"
            f"<details><summary>查看 1× 原尺度局部</summary>"
            f"<img src=\"../zoom/{formula_id}-1x.png\" alt=\"{esc(formula_id)} 1倍放大\"></details>"
            "</article>")

    zh_total_chars = sum(len(row["text"]) for page in manifest["pages"]
                         for row in page["records"] if row["kind"] == "zh")
    zh_unique_chars = len(set("".join(row["text"] for page in manifest["pages"]
                                      for row in page["records"] if row["kind"] == "zh")))
    if glyphs["mode"] == "d-ready-api":
        api_version = glyphs.get("providerReported", {}).get("apiVersion", "")
        script_sha = glyphs.get("metaSummary", {}).get("scriptSha256", "")
        cache_line = (
            f"实际使用 D READY_API <strong>{esc(api_version)}</strong>（脚本 SHA-256 "
            f"<code>{esc(script_sha)}</code>）：输出目录 "
            f"<code>{esc(glyphs.get('directory'))}</code>，"
            f"脚本输出 <code>{esc(glyphs.get('trajectories'))}</code>，"
            f"轨迹 SHA-256 <code>{esc(glyphs.get('trajectoriesSha256'))}</code>。")
    else:
        cache_line = (
            "本运行是 D READY_API 公布前的独立基线，未使用 D 缓存生成的字形；"
            "十行均从已保存轨迹以第十四轮同线宽/PPU/DPI 重绘，并按连续重复点切分 pen-up。"
            "前五行轨迹来自第十四轮（SHA-256 <code>" +
            esc(glyphs["round14"]["trajectoriesSha256"]) + "</code>），"
            "第 6–10 行轨迹由本线以同一 PenGPT-Chinese 5.2M CPU、seed 0、温度 0.7 新生成"
            "（SHA-256 <code>" + esc(glyphs["round15Tail"]["trajectoriesSha256"]) + "</code>）。"
            "D 公布 READY_API 后，最终采用版由本轮 C 的新运行目录消费其接口，见研究与 REPORT。")
    gen_line = []
    if isinstance(metrics.get("glyphModelSeconds"), (int, float)):
        gen_line.append(f"第 6–10 行模型生成（内部计时）{metrics['glyphModelSeconds']:.3f} s")
    elif isinstance(metrics.get("glyphModelSeconds"), dict):
        d = metrics["glyphModelSeconds"]
        gen_line.append(
            "D 生成（内部计时）："
            f"总字次 {d.get('totalChars')}，放置 {d.get('renderedChars')}，"
            f"唯一字 {d.get('uniqueChars')}，未触发新推理的复用 {d.get('cacheHits')} 次，"
            f"新生成 {d.get('newlyGenerated')}，缺字 {d.get('failedChars')}；"
            f"生成 {float(d.get('generationSeconds', 0)):.3f} s、"
            f"模型载入 {float(d.get('modelLoadSeconds', 0)):.3f} s、"
            f"内部总计 {float(d.get('totalWallSeconds', 0)):.3f} s")
    if metrics.get("formulaRenderSeconds") is not None:
        gen_line.append(f"九式渲染（内部计时）{float(metrics['formulaRenderSeconds']):.3f} s")
    gen_line.append(f"本次导出 {metrics['exportWallSeconds']:.3f} s")
    gen_text = "；".join(gen_line)
    pdf = manifest["pdf"]
    pdf_size = pdf.get("mediaBoxPt")
    ink = metrics["inkWidth"]
    build_note = (
        f"十行中文（{zh_total_chars} 字次、{zh_unique_chars} 个不同汉字）与九式按共同稿顺序组成两页；"
        f"第 1 页 {manifest['pages'][0]['items']} 行，第 2 页 {manifest['pages'][1]['items']} 行。"
        "所有中文行与公式均为外部拼排，不是任一模型的原生整页。")

    page_html = []
    for page in manifest["pages"]:
        label = "标题、正文与主样五式" if page["page"] == 1 else "第二节「计算与检验」与复杂公式"
        page_html.append(
            "<section class=\"page-card\">"
            f"<h2>第 {page['page']} 页 · {label}</h2>"
            f"<p class=\"muted\">1536 × 2048 px PNG；{page['items']} 项；页面顶边 {page['top']} px；"
            f"行高 {page['rowHeight']} px；行间隙 {page['rowGap']} px。"
            f"<a href=\"../page-{page['page']}.png\">打开原尺寸 PNG</a></p>"
            f"<a href=\"../page-{page['page']}.png\"><img class=\"page\" src=\"../page-{page['page']}.png\" "
            f"alt=\"第 {page['page']} 页\"></a></section>")

    document = f"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>第十五轮 C · PenGPT × Md2Handwriting 多页手写稿</title>
<style>
:root {{ color-scheme: light; }}
* {{ box-sizing: border-box; }}
body {{ margin: 0; background: #eef1f4; color: #1e2a33;
  font: 16px/1.65 "Microsoft YaHei", "PingFang SC", "Noto Sans CJK SC", sans-serif; }}
main {{ max-width: 1500px; margin: 0 auto; padding: 28px 24px 64px; }}
h1 {{ margin: 0 0 8px; font-size: 1.75rem; }}
h2 {{ margin: 0 0 10px; font-size: 1.25rem; }}
h3 {{ margin: 0 0 4px; font-size: 1.05rem; }}
a {{ color: #1a5e94; }}
.card, .page-card, .formula-card {{ background: #fff; border: 1px solid #d8dee5;
  border-radius: 12px; padding: 20px; margin: 18px 0; box-shadow: 0 1px 2px rgba(0,0,0,.04); }}
.sub {{ color: #4c5b68; margin: 0 0 16px; }}
.muted {{ color: #586775; font-size: .9em; }}
.links a {{ display: inline-block; margin: 0 14px 6px 0; font-weight: 600; }}
.pages {{ display: grid; grid-template-columns: repeat(auto-fit, minmax(360px, 1fr)); gap: 18px; }}
.pages .page-card {{ margin: 0; }}
.page-card img.page {{ display: block; width: 100%; height: auto; border: 1px solid #cfd6dd;
  background: #faf9f3; }}
.formula-grid {{ display: grid; grid-template-columns: repeat(auto-fit, minmax(430px, 1fr)); gap: 16px; }}
.formula-card {{ margin: 0; }}
.formula-card img {{ max-width: 100%; height: auto; background: #faf9f3; border: 1px solid #e1e5e9;
  border-radius: 6px; display: block; }}
.formula-card .latex {{ font-family: Consolas, "Cascadia Mono", monospace; background: #f4f6f8;
  padding: 6px 9px; border-radius: 6px; overflow-wrap: anywhere; }}
.formula-card details {{ margin-top: 10px; }}
.formula-card details summary {{ cursor: pointer; color: #1a5e94; }}
.compare {{ display: grid; grid-template-columns: repeat(auto-fit, minmax(220px, 1fr)); gap: 12px; }}
figure {{ margin: 0; }}
figcaption {{ font-size: .88em; color: #586775; margin-top: 4px; }}
.warn {{ background: #fff7e2; border-left: 4px solid #c78a16; padding: 8px 10px;
  border-radius: 4px; }}
.note {{ background: #f2f7fb; border-left: 4px solid #3d78a8; padding: 10px 12px; border-radius: 4px; }}
table {{ width: 100%; border-collapse: collapse; font-size: .87rem; }}
th, td {{ text-align: left; vertical-align: top; padding: 6px 8px; border-bottom: 1px solid #e2e7ec; }}
th {{ background: #f3f6f9; position: sticky; top: 0; }}
td.content {{ min-width: 220px; }}
code {{ overflow-wrap: anywhere; }}
.table-wrap {{ overflow-x: auto; }}
dl {{ display: grid; grid-template-columns: minmax(140px, 230px) 1fr; gap: 4px 14px; margin: 0; }}
dt {{ color: #4c5b68; }} dd {{ margin: 0; overflow-wrap: anywhere; }}
ul {{ margin: 6px 0; padding-left: 22px; }}
@media print {{ body {{ background: #fff; }} .formula-card, .page-card, .card {{ box-shadow: none; }} }}
</style>
</head>
<body>
<main>
<h1>第十五轮 C · PenGPT 汉字 × Md2Handwriting 公式多页手写稿</h1>
<p class="sub">状态 <strong>{esc(manifest['status'])}</strong> · 生成于 {esc(manifest['generatedAt'])} ·
样式延续第十四轮盲选样张 C（协调甲·蓝黑）。本页为全离线本地预览，无远程字体、脚本或网络资源。</p>
<div class="card links">
<a href="../page-1.png">第 1 页 PNG</a>
<a href="../page-2.png">第 2 页 PNG</a>
<a href="../document.pdf">双页 PDF（{esc(pdf_size[2] if pdf_size else '')} × {esc(pdf_size[3] if pdf_size else '')} pt）</a>
<a href="../manifest.json">完整清单 manifest.json</a>
<a href="../metrics.json">量测 metrics.json</a>
</div>
<div class="card">
<h2>交付概览</h2>
<p>{build_note}</p>
<p>{cache_line}</p>
<p class="note">{gen_text}。各阶段计时边界不同，不将不同进程的内部计时当作单次吞吐。</p>
<dl>
<dt>画面</dt><dd>{manifest['page']['width']} × {manifest['page']['height']} px，背景 <code>{manifest['page']['background']}</code>，统一墨色 <code>{style['ink']}</code></dd>
<dt>汉字尺度</dt><dd>标题 {style['zhTitleScale']}；正文与分节 {style['zhBodyScale']}（第十四轮样张 C 的原始行图 1.60 线宽、0.83 主体缩放）</dd>
<dt>公式设置</dt><dd>Md2Handwriting <code>formula_scale={formula_render['settings']['formula_scale']}</code>、<code>formula_stroke_width={formula_render['settings']['formula_stroke_width']}</code>、<code>math_symbol_bold_strength={formula_render['settings']['math_symbol_bold_strength']}</code>、<code>formula_opacity={formula_render['settings']['formula_opacity']}</code>；落版不再缩放（1.0）</dd>
<dt>水平位置</dt><dd>中文左边缘 {style['left']} px；公式左边缘 {style['formulaInputIndentAbsolute']} px</dd>
<dt>垂直对齐</dt><dd>公式行框中心偏移 {style['formulaOffsetY']} px；中文中心偏移 {style['zhOffsetY']} px</dd>
<dt>实际笔宽（最终页）</dt><dd>汉字池化中位 {ink['zh']['medianPx']} px / 均值 {ink['zh']['meanPx']} px（{ink['zh']['samples']} 脊线样本）；公式池化中位 {ink['formula']['medianPx']} px / 均值 {ink['formula']['meanPx']} px（{ink['formula']['samples']} 样本）</dd>
<dt>PDF</dt><dd>{esc(pdf.get('imageMode'))}；MediaBox {esc(pdf_size)} pt；页面 {manifest['page']['width']}×{manifest['page']['height']}，均 3:4，无拉伸</dd>
<dt>清单</dt><dd>{manifest['inventory']['chineseLines']} 行中文、{manifest['inventory']['formulaInstances']} 个公式实例（{manifest['inventory']['uniqueFormulaIds']} 个唯一公式）、{manifest['inventory']['pages']} 页；逐项见下表</dd>
</dl>
</div>
<div class="pages">
{''.join(page_html)}
</div>
<div class="card">
<h2>公式放大对照（九式）</h2>
<p class="muted">统一从最终页按同一留白（{manifest['zoom']['paddingPx']} px）裁切并放大 2×；矩阵另保留上游原样。公式不写入 ID，ID 仅用于本清单与预览。</p>
<div class="formula-grid">
{''.join(gallery)}
</div>
</div>
<div class="card">
<h2>逐项清点（十行九式，共 {manifest['inventory']['chineseLines'] + manifest['inventory']['formulaInstances']} 项）</h2>
<div class="table-wrap">
<table>
<thead><tr><th>总序</th><th>页</th><th>项目 / 角色</th><th>内容</th><th>源文件</th><th>落版缩放</th>
<th>左上 x, y<br>宽 × 高 px</th><th>行框中位笔宽</th><th>行框中心偏移 px</th><th>异常 / 回退</th></tr></thead>
<tbody>
{''.join(inventory_rows)}
</tbody>
</table>
</div>
</div>
<div class="card">
<h2>方法、修正与已知边界</h2>
<ul>
<li>中文：PenGPT-Chinese 5.2M，seed 0、温度 0.7、CPU；前五行复用第十四轮已保存轨迹生成的行图，仅按样张 C 缩放/着色，后五行由同一权重在本轮生成。所有行保持原始字形与顺序。</li>
<li>公式：统一九式由 Md2Handwriting 提交 <code>{esc(formula_render.get('sourceCommit'))}</code> 的原生渲染器以 seed 0、base size {formula_render.get('baseSize')} 生成；输入与本轮共享九式逐字节一致。</li>
<li>矩阵：上游 <code>\\begin{{pmatrix}}</code> 输出缺外围括号；导出层以同一墨色补绘高括号（{matrix_fix['strokeWidthPx'][0]}–{matrix_fix['strokeWidthPx'][1]} px 笔宽），并在 <code>manifest.json</code> 标为后处理。上游原样保留在 <code>zoom/matrix-upstream-*.png</code>。</li>
<li>其它已知边界：加速度式负号紧贴等号、分段函数两行间距与括号形状等属于上游渲染器原有行为，未手工重绘；全部公式可见且无裁切，未缩小到不可辨认，未静默删式。</li>
<li>验证范围：共同十行九式、固定 seed/输入的本机离线成品；未验证任意长稿、未登 LaTeX、真实作业或正式渲染器接入。字体/权重仅本机研究使用，未打包。</li>
</ul>
</div>
<div class="card">
<h2>本机来源摘要</h2>
<dl>
<dt>稿件</dt><dd><code>{esc(provenance['manuscript']['path'])}</code> · SHA-256 <code>{esc(provenance['manuscript']['sha256'])}</code></dd>
<dt>九式输入</dt><dd><code>{esc(provenance['formulaInput']['path'])}</code> · SHA-256 <code>{esc(provenance['formulaInput']['sha256'])}</code> · 与共享九式一致：{str(provenance['formulaInput']['sameAsShared'])}</dd>
<dt>第 1 页</dt><dd><code>{esc(manifest['pages'][0]['file'])}</code> · SHA-256 <code>{esc(manifest['pages'][0]['sha256'])}</code></dd>
<dt>第 2 页</dt><dd><code>{esc(manifest['pages'][1]['file'])}</code> · SHA-256 <code>{esc(manifest['pages'][1]['sha256'])}</code></dd>
<dt>PDF</dt><dd><code>{esc(pdf['file'])}</code> · SHA-256 <code>{esc(pdf['sha256'])}</code></dd>
</dl>
</div>
</main>
</body>
</html>
"""
    target.write_text(document, encoding="utf-8")
    build_meta = {
        "schema": "pen-mix-r15/preview-1",
        "generatedAt": manifest["generatedAt"],
        "htmlSha256": sha256(target),
        "buildWallSeconds": round(time.perf_counter() - started, 3),
        "localOnly": True,
        "note": "static HTML with relative local image/PDF/JSON links; no browser, network, font or script request",
    }
    (preview / "build-meta.json").write_text(json.dumps(build_meta, ensure_ascii=False, indent=2) + "\n",
                                             encoding="utf-8")
    print(f"preview={target} buildWallSeconds={build_meta['buildWallSeconds']} htmlSha256={build_meta['htmlSha256']}")
if __name__ == "__main__":
    main()
