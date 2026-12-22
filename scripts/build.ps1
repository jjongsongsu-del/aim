$ErrorActionPreference = 'Stop'
Set-Location "$PSScriptRoot/.."
$jdk = Get-ChildItem .local/jdk-21* -Directory | Select-Object -First 1
if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
npm.cmd run build
if ($LASTEXITCODE) { exit $LASTEXITCODE }
& .\backend\gradlew.bat -p backend bootJar
exit $LASTEXITCODE
