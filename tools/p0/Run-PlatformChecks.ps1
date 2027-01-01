# PowerShell 7, Windows, JDK 25. Default mode is local and does not access accounts.
[CmdletBinding(DefaultParameterSetName='Offline')]
param(
    [Parameter(ParameterSetName='Offline')][switch]$Offline,
    [Parameter(ParameterSetName='Offline')][switch]$BrowserFixture,
    [Parameter(ParameterSetName='Offline')][switch]$WatchReplay,
    [Parameter(Mandatory,ParameterSetName='Watch')][switch]$Watch,
    [Parameter(Mandatory,ParameterSetName='Logs')][switch]$Logs,
    [Parameter(Mandatory,ParameterSetName='Categories')][switch]$Categories,
    [Parameter(Mandatory,ParameterSetName='Categories')]
    [Parameter(Mandatory,ParameterSetName='Watch')]
    [Parameter(Mandatory,ParameterSetName='Logs')]
    [ValidateNotNullOrEmpty()][string]$Course,
    [Parameter(ParameterSetName='Watch')][ValidateRange(1,900)][int]$Seconds=180,
    [Parameter(ParameterSetName='Watch')][ValidateNotNullOrEmpty()][string]$Group,
    [string]$Jdk='C:\Program Files\Java\jdk-25'
)
$ErrorActionPreference='Stop'
$oldSkip=$env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD
Push-Location (Join-Path $PSScriptRoot '../..')
try {
    if ($Course -eq '--login') { throw 'Use the separate interactive login step.' }
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD='1'
    $lib='.local/mooc-p0/lib'
    if (!(Test-Path "$lib/playwright-1.55.0.jar")) {
        throw 'Missing Playwright Java jars. Run tools/p0/mooc/Get-ProbeDependencies.ps1 first.'
    }
    $out=if($WatchReplay){'.local/p0-check/watch-replay'}else{".local/p0-check/platform-$($PSCmdlet.ParameterSetName)"}
    [void][IO.Directory]::CreateDirectory((Join-Path $PWD $out))
    $cp="$out;$lib/*"
    $sources=@('yuketang/YuketangRead','yuketang/YuketangWatch','yuketang/YuketangLog')
    $tests=@('YuketangChecks','MoocIdentityTest','MoocRecoveryTest','MoocDeadlineTest','QqInputBoundaryCheck')
    $sources+=@('yuketang/YuketangCategories','yuketang/YuketangCourseCheck')
    if ($WatchReplay -or $BrowserFixture) { $sources+='yuketang/YuketangWatchReplay' }
    if (!$Watch -and !$Logs -and !$Categories -and !$WatchReplay) {
        $tests+=@('YuketangAudit','YuketangLessonChecks')
        $sources+=@('yuketang/YuketangLesson','yuketang/YuketangLessonChecks','yuketang/YuketangAttemptLedger')
        $sources+='yuketang/YuketangQuestionGuard'
        $sources+=@('yuketang/YuketangChecks','yuketang/YuketangAudit','mooc/MoocIdentityTest','mooc/MoocSnapshotProbe',
            'mooc/MoocRecoveryTest','mooc/MoocDeadlineTest','qq/QqInputBoundaryCheck')
        if($BrowserFixture){
            $sources+=@('yuketang/YuketangFixture','yuketang/YuketangRoomFixture')
            $tests+=@('YuketangFixture','YuketangWatchReplay')
        }
    }
    $files=$sources | ForEach-Object { Join-Path $PSScriptRoot "$_.java" }
    & "$Jdk\bin\javac.exe" -encoding UTF-8 -Xlint:all -cp $cp -d $out @files
    if($LASTEXITCODE) {throw 'Compilation failed'}
    if ($WatchReplay) {
        & "$Jdk\bin\java.exe" -cp $cp YuketangWatchReplay --realtime
        if($LASTEXITCODE){throw 'Offline watch replay failed'}
    } elseif ($Watch) {
        $watchArgs=@($Course, $Seconds)
        if ($Group) { $watchArgs+=$Group }
        & "$Jdk\bin\java.exe" -cp $cp YuketangWatch @watchArgs
        if ($LASTEXITCODE) {throw 'Student list observation failed'}
    } elseif ($Categories) {
        & "$Jdk\bin\java.exe" -cp $cp YuketangCategories $Course
        if ($LASTEXITCODE) {throw 'Category observation failed'}
    } elseif ($Logs) {
        & "$Jdk\bin\java.exe" -cp $cp YuketangLog $Course
        if ($LASTEXITCODE) {throw 'Learning log observation failed'}
    } else {
        foreach($name in $tests){
            & "$Jdk\bin\java.exe" -cp $cp $name
            if($LASTEXITCODE){throw "Test failed: $name"}
        }
        & "$PSScriptRoot/weixin/verify.ps1"
        & "$PSScriptRoot/weixin/test-uia.ps1"
        'Offline platform checks completed.'
    }
} finally {
    $env:PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=$oldSkip
    Pop-Location
}
