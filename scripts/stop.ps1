$ErrorActionPreference = 'Stop'
Set-Location "$PSScriptRoot/.."
if (Test-Path .local/server.pid) {
    $serverId = [int](Get-Content .local/server.pid)
    $server = Get-CimInstance Win32_Process -Filter "ProcessId=$serverId"
    if ($server -and $server.Name -eq 'java.exe' -and $server.CommandLine.Contains('-jar backend/build/libs/mdm.jar')) {
        Stop-Process -Id $serverId
        Wait-Process -Id $serverId -Timeout 15 -ErrorAction SilentlyContinue
    }
}
npm.cmd run db -- stop
