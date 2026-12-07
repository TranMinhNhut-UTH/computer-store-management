param([switch]$Apply,[switch]$V20Only,[switch]$WritesStopped,[string]$MysqlHome='C:\Program Files\MySQL\MySQL Server 8.0')
. (Join-Path $PSScriptRoot '..\dev\common.ps1')
if (!$WritesStopped) { throw 'Stop backend/demo and all Workbench clients; pass -WritesStopped only when writers are frozen.' }
if (Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction SilentlyContinue) { throw 'Stop development backend first.' }
$repo=Get-CsmRepository
$sourceHead=(& git -C $repo rev-parse HEAD).Trim()
if ($LASTEXITCODE -ne 0 -or (& git -C $repo status --porcelain --untracked-files=no)) { throw 'Commit tracked source changes before controlled rollout.' }
$previous=@{}; $secret=$null
foreach ($key in @('DB_URL','DB_USERNAME','DB_PASSWORD','CSM_MYSQL_HOME','CSM_ROLLOUT_REPO','CSM_ROLLOUT_SOURCE_HEAD')) { $previous[$key]=[Environment]::GetEnvironmentVariable($key,'Process') }
try {
    Push-Location (Join-Path $repo 'backend')
    try { & .\mvnw.cmd -B '-Dtest=RuntimePermissionMigrationRunnerTest,FinalPolicyMigrationRunnerTest' test-compile surefire:test; if ($LASTEXITCODE -ne 0) { throw 'Runner build/tests failed.' } } finally { Pop-Location }
    $dependencies=Get-CsmRuntimeClasspath $repo
    $classes=Join-Path $repo 'backend\target\final-v1-operation-classes'
    New-Item -ItemType Directory -Path $classes -Force | Out-Null
    $cp=$classes+';'+(Join-Path $repo 'backend\target\classes')+';'+$dependencies
    & javac -cp $cp -d $classes (Join-Path $repo 'scripts\dev\DevelopmentDatabase.java') (Join-Path $PSScriptRoot 'IsolatedRestore.java') (Join-Path $PSScriptRoot 'RuntimePermissionRollout.java')
    if ($LASTEXITCODE -ne 0) { throw 'Operation helper compilation failed.' }
    $env:DB_URL='jdbc:mysql://127.0.0.1:3306/computer_store_dev'
    $env:DB_USERNAME=Read-Host 'MySQL username for V19/V20 preflight/backup/rollout'
    $secret=Read-Host 'MySQL password' -AsSecureString
    if ([string]::IsNullOrWhiteSpace($env:DB_USERNAME) -or !$secret -or $secret.Length -eq 0) { throw 'Credentials required.' }
    $env:DB_PASSWORD=[System.Net.NetworkCredential]::new('', $secret).Password
    $env:CSM_MYSQL_HOME=$MysqlHome; $env:CSM_ROLLOUT_REPO=$repo; $env:CSM_ROLLOUT_SOURCE_HEAD=$sourceHead
    $mode='--preflight-v19'; if ($V20Only) { $mode='--preflight-v20-only' }; if ($Apply) { if ($V20Only) { $mode='--apply-v20-only' } else { $mode='--apply-v19-v20' } }
    & (Get-CsmJavaExecutable) -cp $cp RuntimePermissionRollout $mode '--writers-stopped'
    if ($LASTEXITCODE -ne 0) { throw 'Rollout stopped; inspect sanitized result and actual history. Do not retry automatically.' }
} finally {
    foreach ($key in $previous.Keys) { [Environment]::SetEnvironmentVariable($key,$previous[$key],'Process') }
    if ($secret) { $secret.Dispose() }; $secret=$null; $previous.Clear()
}
