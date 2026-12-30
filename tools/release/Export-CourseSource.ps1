#requires -Version 7.2
[CmdletBinding()]
param([Parameter(Mandatory)][ValidatePattern('^[0-9a-fA-F]{7,40}$')][string]$Commit)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot/CourseSources.ps1"

$snapshot = Get-CourseSnapshot $Commit
$folder = New-CourseDirectory 'source'
$zip = Join-Path $folder "QuietCampus-source-$($snapshot.Commit).zip"
$archive = [IO.Compression.ZipFile]::Open("$zip.pending",[IO.Compression.ZipArchiveMode]::Create)
try {
    foreach ($pair in $snapshot.Entries.GetEnumerator()) {
        $item = $archive.CreateEntry($pair.Key,[IO.Compression.CompressionLevel]::Optimal)
        $item.LastWriteTime = [DateTimeOffset]::new(2000,1,1,0,0,0,[TimeSpan]::Zero)
        $item.ExternalAttributes = [Convert]::ToInt32($pair.Value.Mode,8) -shl 16
        $output = $item.Open()
        try { $output.Write($pair.Value.Bytes,0,$pair.Value.Size) } finally { $output.Dispose() }
    }
} finally { $archive.Dispose() }
[IO.File]::Move("$zip.pending",$zip)
$hash = (Get-FileHash -LiteralPath $zip).Hash
$hash | Set-Content -LiteralPath "$zip.sha256" -Encoding ascii
Write-Host "SOURCE_OK commit=$($snapshot.Commit) files=$($snapshot.Entries.Count) sha256=$hash"
Write-Output $zip
