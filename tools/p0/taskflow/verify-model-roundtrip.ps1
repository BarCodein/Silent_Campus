#requires -Version 7.2
# No free-form inputs or endpoints. The optional budgeted request is a fixed fictional fixture.
[CmdletBinding()]
param([switch] $UseDevelopmentBudget)

$ErrorActionPreference = 'Stop'
if ($args.Count -or $MyInvocation.ExpectingInput) { throw 'Fixed synthetic worksheet only.' }
$helper = Join-Path $PSScriptRoot '../../Invoke-DevelopmentReview.ps1'
$replay = Join-Path $PSScriptRoot 'verify-fill.ps1'
$expected = & $helper -Topic FormDigest
if ($expected -cnotmatch '^[0-9a-f]{64}$') { throw 'Missing test paper.' }
$preflight = @(& $replay)
if ($preflight.Count -ne 1 -or $preflight[0] -cnotmatch "^TASKFLOW_FILL_OK checks=[0-9]+ pageRequests=0 markdownSha256=$expected$") {
    throw 'Chrome extraction and fixed model input differ. No request was made.'
}
$preflight[0]
if (!$UseDevelopmentBudget) { 'TASKFLOW_MODEL_SKIPPED'; return }
& $helper -Topic SelfTest
$response = @(& $helper -Topic FormReplay)
if ($response.Count -ne 2 -or $response[0].Topic -cne 'FormReplay' -or $response[1] -isnot [string]) {
    throw 'Unexpected response. No form interaction.'
}
$usage = $response[0]
"REVIEW_BUDGET input=$($usage.Input) output=$($usage.Output) cumulativeMicroYuan=$($usage.UpperMicroYuan)"
# Feed the single, untrusted line as data only. No shell interpretation, no response files.
$result = @($response[1] | & $replay)
if ($result.Count -ne 1 -or $result[0] -cnotmatch "^TASKFLOW_FILL_REPLAY_OK result=(DRAFT|PARTIAL) checks=[0-9]+ pageRequests=0 markdownSha256=$expected$") {
    throw 'The test page did not confirm the local values.'
}
$result[0]
