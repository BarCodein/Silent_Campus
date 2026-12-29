param(
    [Parameter(Mandatory, ParameterSetName='Login')][switch] $Login,
    [Parameter(Mandatory, ParameterSetName='Sync')][ValidateNotNullOrEmpty()][string] $Course,
    [string] $Jdk = 'C:\Program Files\Java\jdk-25'
)
$ErrorActionPreference = 'Stop'
$oldSkip = $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
Push-Location (Join-Path $PSScriptRoot '../../..')
try {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = '1'
    $out = '.local/mooc-p0/classes'
    $cp = "$out;.local/mooc-p0/lib/*"
    if (!(Test-Path '.local/mooc-p0/lib/driver-bundle-1.55.0.jar')) {
        throw 'Run tools/p0/mooc/Get-ProbeDependencies.ps1 from the project root first.'
    }
    [void][IO.Directory]::CreateDirectory((Join-Path $PWD $out))
    & "$Jdk\bin\javac.exe" -encoding UTF-8 -cp $cp -d $out tools/p0/mooc/MoocSession.java tools/p0/mooc/MoocRead.java
    if ($LASTEXITCODE) { throw 'Compilation failed' }
    if ($Login) {
        & "$Jdk\bin\java.exe" -cp $cp MoocSession
    } else {
        & "$Jdk\bin\java.exe" -cp $cp MoocRead $Course
    }
    if ($LASTEXITCODE) { throw 'Probe stopped. Review the reported stage.' }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD = $oldSkip
    Pop-Location
}
