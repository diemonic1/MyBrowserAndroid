# Checks whether the external services the Android browser depends on are alive: translation, suggestions, search by photo, weather, extensions and others.
# Run:  powershell -ExecutionPolicy Bypass -File check-services.ps1
# Runs on the computer, no phone needed. Exit code: 0 = no failures, 1 = there are failures, 3 = the check did not start.
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$report = Join-Path $PSScriptRoot 'app\build\reports\services.txt'
if (Test-Path $report) { Remove-Item $report }
Write-Host 'Building the check, the first time takes up to two minutes...'
$log = & (Join-Path $PSScriptRoot 'gradlew.bat') -p $PSScriptRoot checkServices --console=plain -q 2>&1
$code = $LASTEXITCODE
if (-not (Test-Path $report)) {
    $log | ForEach-Object { Write-Host $_ }
    Write-Host 'The check did not start: this is an error in the code or the build, not in the services.' -ForegroundColor Red
    exit 3
}
foreach ($line in Get-Content $report -Encoding UTF8) {
    if ($line -match '^\s+(\[.{8}\])(.*)$') {
        $color = if ($Matches[1] -match 'OK') { 'Green' } elseif ($Matches[1] -match 'FAIL') { 'Red' } else { 'Yellow' }
        Write-Host "  $($Matches[1])" -ForegroundColor $color -NoNewline
        Write-Host $Matches[2]
    }
    elseif ($line -match '^RESULT') { Write-Host $line -ForegroundColor $(if ($line -match 'all \d+') { 'Green' } elseif ($line -match 'no failures') { 'Yellow' } else { 'Red' }) }
    else { Write-Host $line }
}
exit $(if ($code -eq 0) { 0 } else { 1 })
