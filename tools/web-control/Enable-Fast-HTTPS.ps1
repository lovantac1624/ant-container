$ErrorActionPreference = 'Stop'

$launcher = Join-Path $PSScriptRoot 'Start-Ant-Web-Control.cmd'
$binaryDirectory = $PSScriptRoot
if (-not (Test-Path -LiteralPath (Join-Path $binaryDirectory 'ant-web-control-stream.exe') -PathType Leaf)) {
    $binaryDirectory = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..\build\web-control'))
}
$stream = (Resolve-Path -LiteralPath (Join-Path $binaryDirectory 'ant-web-control-stream.exe')).Path
$previous = @(Join-Path $binaryDirectory 'ant-web-control.exe')
$bundle = Split-Path -Leaf $binaryDirectory
$parent = Split-Path -Parent $binaryDirectory
if ($bundle -in @('fast-https', 'xep-gach')) {
    $previous += Join-Path $parent 'ant-web-control.exe'
}
if ($bundle -eq 'xep-gach') {
    $previous += Join-Path $parent 'fast-https\ant-web-control-stream.exe'
    $previous += Join-Path $parent 'ant-web-control-stream.exe'
}
$listeners = @(Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue)
$replace = @()
foreach ($entry in $listeners) {
    $process = Get-Process -Id $entry.OwningProcess
    if ($entry.LocalAddress -ne '127.0.0.1' -or ($process.Path -ne $stream -and $process.Path -notin $previous)) {
        throw 'Port 8080 is occupied by another program. That program has been left running.'
    }
    if ($process.Path -in $previous) { $replace += $process }
}
foreach ($process in $replace) {
    Write-Host 'Stopping the previous local Ant Container relay. Leave cloudflared running.'
    Stop-Process -InputObject $process
    if (-not $process.WaitForExit(5000)) {
        throw 'The previous Ant Container relay is still stopping.'
    }
}

& $launcher stream
exit $LASTEXITCODE
