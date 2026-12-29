# Physical and approximate source lines. No compiler output, vendored jars or generated roots.
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $modules = ([xml](Get-Content -Raw pom.xml)).project.modules.module
    $roots = [ordered]@{
        Main = @($modules | ForEach-Object { "$_/src/main/java" })
        Test = @($modules | ForEach-Object { "$_/src/test/java" })
        P0 = @('tools/p0')
    }
    # Preserve quoted literals and newlines while removing Java comments.
    $tokens = [regex]'(?s)""".*?"""|"(?:\\.|[^"\\])*"|''(?:\\.|[^''\\])*''|//[^\r\n]*|/\*.*?\*/'
    foreach ($bucket in $roots.Keys) {
        $physical = $code = $files = 0
        foreach ($dir in $roots[$bucket]) {
            if (!(Test-Path $dir)) { continue }
            foreach ($file in (Get-ChildItem $dir -Recurse -File -Filter '*.java')) {
                $files++
                $lines = [IO.File]::ReadAllLines($file.FullName)
                $physical += $lines.Length
                $stripped = $tokens.Replace(($lines -join [Environment]::NewLine), {
                    param($match)
                    if ($match.Value.StartsWith('/')) { return ($match.Value -replace '[^\r\n]', '') }
                    return $match.Value
                })
                $code += [regex]::Matches($stripped, '(?m)^[^\S\r\n]*\S').Count
            }
        }
        [pscustomobject]@{ Group = $bucket; Files = $files; Physical = $physical; EstimatedCode = $code }
    }
} finally {
    Pop-Location
}
