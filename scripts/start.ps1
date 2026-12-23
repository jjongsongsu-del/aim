param([switch]$WebOnly)
$ErrorActionPreference = 'Stop'
Set-Location "$PSScriptRoot/.."
$jdk = Get-ChildItem .local/jdk-21* -Directory | Select-Object -First 1
$java = if ($jdk) { Join-Path $jdk.FullName 'bin/java.exe' } else { (Get-Command java.exe).Source }
if (!(Test-Path 'backend/build/libs/mdm.jar')) { throw 'Run scripts/build.ps1 first.' }
npm.cmd run db
if ($LASTEXITCODE) { throw 'PostgreSQL failed to start.' }
$env:MDM_DB_PASSWORD = Get-Content .local/pg-app -Raw
. "$PSScriptRoot/meta-env.ps1"
$env:SPRING_PROFILES_ACTIVE = 'local'
$base = 'http://127.0.0.1:18180/'
function Test-MdmReady {
    try { return (Invoke-WebRequest -UseBasicParsing -Uri $base -TimeoutSec 2).Content.Contains('<title>AiM') }
    catch { return $false }
}
if (!(Test-MdmReady)) {
    $server = Start-Process -FilePath $java -ArgumentList '-jar','backend/build/libs/mdm.jar' -WindowStyle Hidden -PassThru -RedirectStandardOutput .local/mdm.log -RedirectStandardError .local/mdm-error.log
    $server.Id | Set-Content .local/server.pid
    for ($i=0; $i -lt 60; $i++) {
        if ($server.HasExited) { throw 'Server failed. Check .local/mdm.log and .local/mdm-error.log' }
        if (Test-MdmReady) { break }
        Start-Sleep -Seconds 1
    }
}
if (!(Test-MdmReady)) { throw 'Timed out waiting for AiM.' }
Write-Host $base
if (!$WebOnly) { npm.cmd run desktop }
