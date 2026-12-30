#requires -Version 7.2
# Shared packaging policy. Git object IDs are the only source of course content.
Set-StrictMode -Version Latest
$CourseRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).Path
$CourseLane = Join-Path $CourseRoot '.local/release/04'

function Start-CourseGit([string[]]$Arguments) {
    $command = [Diagnostics.ProcessStartInfo]::new()
    $command.FileName = 'git.exe'
    $command.WorkingDirectory = $CourseRoot
    $command.UseShellExecute = $false
    $command.CreateNoWindow = $true
    $command.RedirectStandardOutput = $true
    $command.RedirectStandardInput = $true
    $command.Environment['GIT_NO_LAZY_FETCH'] = '1'
    $command.Environment['GIT_NO_REPLACE_OBJECTS'] = '1'
    $command.Environment['GIT_TERMINAL_PROMPT'] = '0'
    foreach ($name in 'GIT_DIR','GIT_WORK_TREE','GIT_INDEX_FILE','GIT_OBJECT_DIRECTORY','GIT_ALTERNATE_OBJECT_DIRECTORIES') {
        [void]$command.Environment.Remove($name)
    }
    foreach ($arg in $Arguments) { $command.ArgumentList.Add($arg) }
    return [Diagnostics.Process]::Start($command)
}

function Read-CourseGit([string[]]$Arguments) {
    $git = Start-CourseGit $Arguments
    try {
        $git.StandardInput.Close()
        $value = $git.StandardOutput.ReadToEnd()
        if (!$git.WaitForExit(30000) -or $git.ExitCode) { throw 'Cannot read local Git snapshot.' }
        return $value.TrimEnd()
    } finally { $git.Dispose() }
}

function Test-CoursePath([string]$Name) {
    # The desktop integration fixture lives in app's test tree. Resolve this exact exception
    # before rejecting all other module/package mismatches.
    if ($Name -ceq 'app/src/test/java/org/quietcampus/desktop/SampleSelection.java') { return $true }
    $modules = '(?:app|core|domain|desktop|plugin-api|storage-sqlite|plugins/(?:demo|dingtalk|teaching|mooc|yuketang))'
    if ($Name -cmatch ('^(' + $modules + ')/src/(main|test)/java/org/quietcampus/([a-z]+)/([a-zA-Z][a-zA-Z0-9_]*)\.java$')) {
        $package = switch ($Matches[1]) {
            'plugin-api' { 'api' }
            'storage-sqlite' { 'storage' }
            default { $Matches[1].Split('/')[-1] }
        }
        return $package -ceq $Matches[3] -and $Matches[4] -notmatch '(?:^P0|P0Probe|DevelopmentReview|DevelopmentKey)'
    }
    if ($Name -cmatch '^app/src/(?:main|test)/java/org/quietcampus/app/extensions/([A-Za-z][A-Za-z0-9_]*)\.java$') {
        return $Matches[1] -notmatch '(?:^P0|P0Probe|DevelopmentReview|DevelopmentKey)'
    }
    return $Name -cin @(
        'pom.xml','mvnw','mvnw.cmd','.mvn/wrapper/maven-wrapper.properties',
        'tools/dev.ps1','tools/Measure-Java.ps1','docs/delivery/windows.md','docs/delivery/source.md',
        'desktop/src/main/resources/org/quietcampus/desktop/inbox.css',
        'plugins/demo/src/main/resources/META-INF/services/org.quietcampus.api.CampusPlugin',
        'storage-sqlite/src/test/verify-load.ps1','storage-sqlite/src/test/verify-recovery.ps1',
        'plugins/teaching/src/test/verify-browser.ps1',
        'examples/campus-extension/build.ps1','examples/campus-extension/README.md',
        'examples/campus-extension/src/main/resources/META-INF/services/org.quietcampus.api.CampusPlugin'
    ) -or $Name -cmatch ('^' + $modules + '/pom\.xml$') -or
        $Name -cmatch '^examples/campus-extension/src/(check|main)/java/org/quietcampus/(check|example)/[A-Za-z][A-Za-z0-9_]*\.java$' -or
        $Name -cmatch '^tools/release/(?:Build-Portable\.ps1|Build-UserInstaller\.ps1|Test-(?:Portable|Practice|UserInstaller|ReleaseInventory)\.ps1|THIRD-PARTY\.txt|(?:UserInstaller|PracticeProbe)\.cs|AsInvoker\.manifest)$'
}

function Read-CourseBytes([IO.Stream]$Stream,[int]$Length) {
    $data = [byte[]]::new($Length)
    $offset = 0
    while ($offset -lt $Length) {
        $n = $Stream.Read($data,$offset,$Length - $offset)
        if ($n -lt 1) { throw 'Unexpected end of source data.' }
        $offset += $n
    }
    return ,$data
}

function Get-CourseSnapshot([string]$Commit) {
    if ($Commit -notmatch '^[a-fA-F0-9]{7,40}$') { throw 'Supply a local commit hash.' }
    $id = Read-CourseGit @('rev-parse','--verify','--end-of-options',"$Commit^{commit}")
    if ($id -cnotmatch '^[a-f0-9]{40}$') { throw 'Unexpected commit object.' }
    $tree = Read-CourseGit @('ls-tree','-r','-l','--full-tree',$id,'--','pom.xml','mvnw','mvnw.cmd',
        '.mvn/wrapper/maven-wrapper.properties','tools/dev.ps1','tools/Measure-Java.ps1','tools/release',
        'docs/delivery','app','core','desktop','domain','plugin-api','plugins','storage-sqlite','examples/campus-extension')
    $entries = [ordered]@{}
    $total = 0
    foreach ($line in $tree.Split([char]10)) {
        if ($line.TrimEnd() -cnotmatch '^(\d+) (\w+) ([0-9a-f]{40})\s+(\d+|-)\t(.+)$') { throw 'Unexpected tree record.' }
        $name = $Matches[5]
        if (!(Test-CoursePath $name)) { continue }
        if ($Matches[1] -notin '100644','100755' -or $Matches[2] -ne 'blob' -or $entries.Contains($name) -or
                $name -match '(^|/)(?:nul|con|prn|aux|com\d|lpt\d)(\.|/|$)') { throw 'Unsupported Git entry or path collision.' }
        $size = [int]$Matches[4]
        $total += $size
        if ($size -gt 2097152 -or $total -gt 33554432) { throw 'Unexpected source size.' }
        $entries[$name] = [pscustomobject]@{ Id=$Matches[3]; Size=$size; Mode=$Matches[1]; Bytes=$null }
    }
    foreach ($required in 'pom.xml','mvnw','mvnw.cmd','.mvn/wrapper/maven-wrapper.properties','tools/dev.ps1',
        'app/src/main/java/org/quietcampus/app/Main.java','examples/campus-extension/build.ps1','plugins/teaching/pom.xml') {
        if (!$entries.Contains($required)) { throw "Incomplete course snapshot, missing $required" }
    }
    if ($entries.Contains('app/src/test/java/org/quietcampus/app/StudyWindowCheck.java') -and
            !$entries.Contains('app/src/test/java/org/quietcampus/desktop/SampleSelection.java')) {
        throw 'The study workflow requires the desktop integration fixture.'
    }
    $git = Start-CourseGit @('cat-file','--batch')
    try {
        $inputStream = $git.StandardInput.BaseStream
        $outputStream = $git.StandardOutput.BaseStream
        $utf8 = [Text.UTF8Encoding]::new($false,$true)
        foreach ($entry in $entries.Values) {
            $request = [Text.Encoding]::ASCII.GetBytes($entry.Id + [char]10)
            $inputStream.Write($request,0,$request.Length)
            $inputStream.Flush()
            $header = $entry.Id + ' blob ' + $entry.Size + [char]10
            if ([Text.Encoding]::ASCII.GetString((Read-CourseBytes $outputStream $header.Length)) -cne $header) {
                throw 'Unexpected local Git blob.'
            }
            $entry.Bytes = Read-CourseBytes $outputStream $entry.Size
            if ($outputStream.ReadByte() -ne 10) { throw 'Incomplete Git object.' }
            $content = $utf8.GetString($entry.Bytes)
            if ($content -match '(?i)\x00|-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----|[A-Z]:[\\/]Users[\\/][^\\/]+[\\/]|(?:[a-z]+://)[^\s/:@]+:[^\s/@]+@|(?m)^\s*(?:api[_-]?key|access[_-]?token|password)\s*=\s*[a-z0-9_./+-]{12,}') {
                throw 'A source file needs local privacy review.'
            }
        }
        $git.StandardInput.Close()
        if (!$git.WaitForExit(10000) -or $git.ExitCode) { throw 'Git object read failed.' }
    } finally {
        if (!$git.HasExited) { $git.Kill() }
        $git.Dispose()
    }
    return [pscustomobject]@{ Commit=$id; Entries=$entries; Size=$total }
}

function New-CourseDirectory([string]$Label) {
    $folder = Join-Path $CourseLane ($Label + '-' + [guid]::NewGuid().ToString('N').Substring(0,12))
    [void](New-Item -ItemType Directory -Path $folder)
    return $folder
}
