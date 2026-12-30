# 作业图片 PDF 导出

## 交接给 01

在桌面模块后台线程调用 `StudyPdf.write(paper, out)`。传入预览使用的同一份 `StudyPaper` 和从零位置开始的新二进制输出流。编码器不会创建文件、缓存到磁盘、刷新或关闭输出流。宿主负责选择文件、关闭输出流、成功后发布和失败清理。取消时中断导出线程，写入期间发现中断会保留中断标志并抛出 `CancellationException`，输出故障向上抛出 `IOException`。不要发布失败或取消时留下的字节。

每页按 `render(index)` 的顺序铺满纵向 A4，保留 1240 × 1754 的 RGB 像素，以 Flate 无损压缩。每次仅绘制一页，按行编码并释放图像。输出为普通未加密图片 PDF，不能直接选择文字或还原草稿。宿主应提示用户检查内容和保存位置。

## 复验

在项目根目录运行。以下检查只使用合成材料。

```powershell
& ./tools/dev.ps1 verify -Module desktop -Offline
$cp = 'desktop/target-desktop/classes;desktop/target-desktop/test-classes'
& 'C:/Program Files/Java/jdk-25/bin/java.exe' -Xmx48m '-Djava.awt.headless=true' -cp $cp org.quietcampus.desktop.StudyPdfTest --max
```

开发前 core 267 项、desktop 74 项通过。最终 core 267 项、desktop 80 项通过，均无失败或跳过。其中 `StudyPdfTest` 新增 5 项，覆盖交叉引用与流长度、多页顺序、逐行像素、流所有权、输出失败及中断。另有 1 项来自同期的桌面开发。限堆检查输出 `PDF_MAX_OK pages=32`，使用内存空输出流。

以下可选验证使用本机现有的 Poppler、PyMuPDF 和 Pillow。通过内存传递合成 PDF 与预览 PNG，无须生成中间文件。实测两页共 253703 字节，Poppler 确认 PDF 1.4、纵向 A4，PyMuPDF 未触发修复。两页内嵌图像和按预览分辨率重新渲染的 RGB 像素均与预览逐字节相同。文件大小取决于内容与本机字体。

```powershell
@'
from io import BytesIO
from subprocess import run
from PIL import Image
import pymupdf as fitz

def sample(*args):
    return run(["C:/Program Files/Java/jdk-25/bin/java.exe", "-Djava.awt.headless=true", "-cp",
                "desktop/target-desktop/classes;desktop/target-desktop/test-classes",
                "org.quietcampus.desktop.StudyPdfTest", *args], capture_output=True, check=True).stdout

raw = sample()
assert b"A4" in run(["pdfinfo", "-"], input=raw, capture_output=True, check=True).stdout
with fitz.open(stream=raw, filetype="pdf") as doc:
    assert not doc.is_repaired and len(doc) > 1
    for i, page in enumerate(doc):
        assert len(page.get_images()) == 1
        preview = Image.open(BytesIO(sample("--preview", str(i)))).convert("RGB")
        image = fitz.Pixmap(doc, page.get_images()[0][0])
        scale = fitz.Matrix(preview.width / page.rect.width, preview.height / page.rect.height)
        raster = page.get_pixmap(matrix=scale, alpha=False)
        assert image.samples == preview.tobytes() == raster.samples
    print("PDF_CHECK_OK", len(doc), len(raw))
'@ | python -B -
```

未验证真实个人材料、系统另存为窗口、实际打印或平台接收。文件发布及 UI 联调由 01 负责。
