$ErrorActionPreference = 'Stop'
Set-Location "$PSScriptRoot/.."
$jdk = Get-ChildItem .local/jdk-21* -Directory | Select-Object -First 1
if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
$env:MDM_DB_PASSWORD = Get-Content .local/pg-app -Raw
. "$PSScriptRoot/meta-env.ps1"
$env:SPRING_PROFILES_ACTIVE = 'local'
& .\backend\gradlew.bat -p backend bootRun
exit $LASTEXITCODE
