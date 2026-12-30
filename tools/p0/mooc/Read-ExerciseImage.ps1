#requires -Version 5.1
# Private stdin/stdout bridge. Only memory streams are used, with no input or output path.
param()
$ErrorActionPreference = 'Stop'
try {
    if ($args.Count -or ![Console]::IsInputRedirected -or ![Console]::IsOutputRedirected) { exit 2 }
    Add-Type -AssemblyName System.Runtime.WindowsRuntime
    [void][Windows.Media.Ocr.OcrEngine, Windows.Foundation, ContentType=WindowsRuntime]
    [void][Windows.Media.Ocr.OcrResult, Windows.Foundation, ContentType=WindowsRuntime]
    [void][Windows.Graphics.Imaging.BitmapDecoder, Windows.Foundation, ContentType=WindowsRuntime]
    [void][Windows.Graphics.Imaging.SoftwareBitmap, Windows.Foundation, ContentType=WindowsRuntime]
    [void][Windows.Globalization.Language, Windows.Globalization, ContentType=WindowsRuntime]
    $bridge = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
        $_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and $_.GetParameters().Count -eq 1 -and
        $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation' + [char]96 + '1'
    } | Select-Object -First 1
    function Wait-ImageOperation([object]$Operation, [Type]$Type) {
        $job = $bridge.MakeGenericMethod($Type).Invoke($null,@($Operation))
        if (!$job.Wait(12000)) { throw 'Timed out.' }
        $job.GetAwaiter().GetResult()
    }
    $lang = [Windows.Globalization.Language]::new('zh-Hans-CN')
    $engine = [Windows.Media.Ocr.OcrEngine]::TryCreateFromLanguage($lang)
    if (!$engine) { exit 3 }
    for ($i=0; $i -lt 6; $i++) {
        $line = [Console]::ReadLine()
        if ($null -eq $line) { break }
        if ($line.Length -gt 5000000) { exit 4 }
        $bytes = [Convert]::FromBase64String($line)
        $stream = [IO.MemoryStream]::new($bytes, $false)
        $inputImage = [System.IO.WindowsRuntimeStreamExtensions]::AsRandomAccessStream($stream)
        try {
            $decoder = Wait-ImageOperation ([Windows.Graphics.Imaging.BitmapDecoder]::CreateAsync($inputImage)) ([Windows.Graphics.Imaging.BitmapDecoder])
            if ($decoder.PixelWidth -gt 3200 -or $decoder.PixelHeight -gt 2800) { exit 5 }
            $bitmap = Wait-ImageOperation ($decoder.GetSoftwareBitmapAsync()) ([Windows.Graphics.Imaging.SoftwareBitmap])
            try {
                $result = Wait-ImageOperation ($engine.RecognizeAsync($bitmap)) ([Windows.Media.Ocr.OcrResult])
                $text = ($result.Lines | ForEach-Object { $_.Text }) -join [char]10
                [Console]::WriteLine([Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes([string]$text)))
            } finally { $bitmap.Dispose() }
        } finally {
            $inputImage.Dispose()
            $stream.Dispose()
            [Array]::Clear($bytes,0,$bytes.Length)
        }
    }
} catch { exit 6 }
