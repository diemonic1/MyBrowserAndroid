# Проверяет, живы ли внешние сервисы, к которым привязан браузер на Android: перевод, подсказки, поиск по фото, погода, расширения и другие.
# Запуск:  powershell -ExecutionPolicy Bypass -File check-services.ps1
# Идёт на компьютере, телефон не нужен. Код выхода: 0 — сбоев нет, 1 — есть сбои, 3 — проверка не запустилась.
[Console]::OutputEncoding = [System.Text.Encoding]::UTF8
$report = Join-Path $PSScriptRoot 'app\build\reports\services.txt'
if (Test-Path $report) { Remove-Item $report }
Write-Host 'Собираю проверку, первый раз это до двух минут...'
$log = & (Join-Path $PSScriptRoot 'gradlew.bat') -p $PSScriptRoot checkServices --console=plain -q 2>&1
$code = $LASTEXITCODE
if (-not (Test-Path $report)) {
    $log | ForEach-Object { Write-Host $_ }
    Write-Host 'Проверка не запустилась: это ошибка в коде или сборке, а не в сервисах.' -ForegroundColor Red
    exit 3
}
foreach ($line in Get-Content $report -Encoding UTF8) {
    if ($line -match '^\s+(\[.{8}\])(.*)$') {
        $color = if ($Matches[1] -match 'OK') { 'Green' } elseif ($Matches[1] -match 'СБОЙ') { 'Red' } else { 'Yellow' }
        Write-Host "  $($Matches[1])" -ForegroundColor $color -NoNewline
        Write-Host $Matches[2]
    }
    elseif ($line -match '^ИТОГ') { Write-Host $line -ForegroundColor $(if ($line -match 'все \d+') { 'Green' } elseif ($line -match 'сбоев нет') { 'Yellow' } else { 'Red' }) }
    else { Write-Host $line }
}
exit $(if ($code -eq 0) { 0 } else { 1 })
