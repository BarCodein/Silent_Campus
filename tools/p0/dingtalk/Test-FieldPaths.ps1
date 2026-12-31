# Local P0 regression only. The private field archive is optional and never redistributed.
[CmdletBinding()]
param([string]$Jdk = 'C:\Program Files\Java\jdk-25')
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '../../..')
try {
    $archive = 'target-round7/A'
    $original = "$archive/Field.java"
    if ((Get-FileHash -LiteralPath $original -Algorithm SHA256).Hash -ne
            '5DDD9D0F79D068E8B073FBDB7318779C183895F4EA02A732464DF11836253C61') {
        throw 'Different observation revision. Do not patch.'
    }
    $dir = 'target-night31/path-regression-' + [guid]::NewGuid().ToString('N')
    $null = New-Item -ItemType Directory -Path $dir
    Copy-Item -LiteralPath $original -Destination "$dir/Field.java"
    $patch = 'tools/p0/dingtalk/field-single-path.patch'
    & git apply --check --directory=$dir $patch
    if ($LASTEXITCODE) { throw 'Unexpected patch context' }
    & git apply --directory=$dir $patch
    if ($LASTEXITCODE) { throw 'Patch failed' }
    $cp = "$archive/field-lib/*;$archive/observe"
    & "$Jdk/bin/javac.exe" --release 21 -encoding UTF-8 -proc:none -cp $cp -d $dir "$dir/Field.java"
    if ($LASTEXITCODE) { throw 'Compilation failed' }
    $code = & "$Jdk/bin/javap.exe" -classpath $dir -p -c org.quietcampus.app.Field
    if ($LASTEXITCODE -or ($code -match 'PersonalCheck.executable|DwsLocation.executable')) {
        throw 'Independent DWS lookup detected'
    }
    $body = Get-Content "$dir/Field.java" -Raw -Encoding UTF8
    foreach ($expected in 'Files.isExecutable(exe)', 'new DwsHistoryReader(exe,bindings)',
                          'new DwsEvents(exe,bindings)', 'watch(events,source,history,observation)') {
        if (!$body.Contains($expected)) { throw 'Missing shared executable guard' }
    }
    # Retain only imports, counters and watch(). No vault, original main, launch or DWS command.
    $start = $body.IndexOf('    public static void main(')
    $watch = $body.IndexOf('    static void watch(')
    if ($start -lt 0 -or $watch -le $start) { throw 'Unexpected archive layout' }
    $fixture = ($body.Substring(0, $start) + $body.Substring($watch)).
        Replace('public final class Field {','final class Replay {').
        Replace('Clock.systemUTC()', 'new FieldFixture.Tick()').
        Replace('CampusPlugin.Origin.LIVE','CampusPlugin.Origin.DEMO').
        Replace('DwsEvents events','FieldFixture events')
    if ($fixture -match 'PersonalVault|static void main|new Dws|Origin.LIVE|ProcessBuilder|event[s]?.start') {
        throw 'Replay must not access transport'
    }
    Set-Content "$dir/Replay.java" -Value $fixture -Encoding utf8
    $test = Join-Path $PSScriptRoot 'FieldFixture.java'
    & "$Jdk/bin/javac.exe" --release 21 -encoding UTF-8 -proc:none -cp $cp -d $dir "$dir/Replay.java" $test
    if ($LASTEXITCODE) { throw 'Fixture compilation failed' }
    & "$Jdk/bin/java.exe" -cp "$dir;$cp" org.quietcampus.app.FieldFixture
    if ($LASTEXITCODE) { throw 'Replay failed' }
} finally {
    Pop-Location
}
