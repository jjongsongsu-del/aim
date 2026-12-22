# Run only against the local development server and its matching database.
$ErrorActionPreference = 'Stop'
Set-Location (Split-Path -Parent $PSScriptRoot)
$env:MDM_URL = 'http://127.0.0.1:18180'
$mode = Invoke-RestMethod "$env:MDM_URL/api/v1/mode"
if ($mode.data -ne $true) { throw 'Local profile required' }
$jdk = Get-ChildItem .local/jdk-21* -Directory | Select-Object -First 1
if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
if (!$env:JAVA_HOME) { throw 'JAVA_HOME must point to JDK 21' }
& .\backend\gradlew.bat -p backend --offline publicContract --rerun-tasks
if ($LASTEXITCODE) { throw 'Public API simulation failed' }
foreach ($file in @('migration-test','schema-test','contract-test','bulk-test','workflow-test','graph-test','graph-ui','delivery-test','refine-test','metadata-test','catalog-test','test','catalog-ui','desktop-test','auth-test','collection-test')) {
    Write-Host "Testing $file"
    node "scripts/$file.mjs"
    if ($LASTEXITCODE) { throw "$file failed" }
}
