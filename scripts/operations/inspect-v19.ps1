param([string]$BackupDirectory='', [string]$MysqlHome='C:\Program Files\MySQL\MySQL Server 8.0', [switch]$BackupOnly)
$ErrorActionPreference='Stop'
function Test-SameValues($Before,$After) {
    $left=@($Before | Where-Object {$null -ne $_}); $right=@($After | Where-Object {$null -ne $_})
    if ($left.Count -ne $right.Count) { return $false }
    if (!$left.Count) { return $true }
    return !(Compare-Object -ReferenceObject $left -DifferenceObject $right -CaseSensitive)
}
function Get-V19LiveSummary($live,$history,$backupPairs,$codes,$targetPairs,$beforeCodes) {
    $beforeTarget=@($backupPairs | Where-Object {($_ -split ':')[1] -in $codes} | Sort-Object)
    $row19=@($live.history | Where-Object {$_.version -eq '19'})
    $state='NOT_RECORDED (pending/unapplied; not success)'
    if ($row19.Count -eq 1) { if ($row19[0].success -eq 1) { $state='SUCCESS' } else { $state='FAILED' } }
    if ($row19.Count -gt 1) { $state='CONFLICT: duplicate V19 history' }
    $liveTarget=@($live.grants | Where-Object {($_ -split ':')[1] -in $codes} | Sort-Object)
    $liveCodes=@($live.targetCodes | Where-Object {$_} | Sort-Object)
    $dml='DIFFERENT_OR_PARTIAL; inspect before any action'
    if ((Test-SameValues $beforeTarget $liveTarget) -and (Test-SameValues $beforeCodes $liveCodes)) { $dml='NO_V19_CHANGE_VISIBLE (never started or rolled back; state alone cannot distinguish)' }
    elseif ($liveTarget.Count -eq 17 -and $liveCodes.Count -eq 11 -and (Test-SameValues $targetPairs $liveTarget)) { $dml='COMPLETE_V19_PAYLOAD_VISIBLE (committed rows visible to separate read-only session)' }
    $oldHistory=@($history | Sort-Object {[int]$_.version} | ForEach-Object {"$($_.version):$($_.checksum):$($_.success)"})
    $currentHistory=@($live.history | Where-Object {[int]$_.version -le 18} | Sort-Object {[int]$_.version} | ForEach-Object {"$($_.version):$($_.checksum):$($_.success)"})
    $otherBefore=@($backupPairs | Where-Object {($_ -split ':')[1] -notin $codes} | Sort-Object)
    $otherAfter=@($live.grants | Where-Object {($_ -split ':')[1] -notin $codes} | Sort-Object)
    Write-Output ([pscustomobject]@{Target='127.0.0.1:3306/computer_store_dev';V19=$state;V19Checksum=($row19 | ForEach-Object {$_.checksum});V19DML=$dml;V1To18HistoryMatchesBackup=(Test-SameValues $oldHistory $currentHistory);LivePermissionCount=$live.permissionCount;LiveGrantCount=@($live.grants).Count;LiveTargetCodes=$liveCodes.Count;LiveTargetPairs=$liveTarget.Count;OtherGrantMappingsMatchBackup=(Test-SameValues $otherBefore $otherAfter)})
}
$repo=[IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
if (!$BackupDirectory) {
    $latest=Get-ChildItem (Join-Path $env:USERPROFILE 'CSM-Backups') -Directory -Filter 'computer_store_dev_pre_v19_*' | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if (!$latest) { throw 'No pre-V19 backup found.' }; $BackupDirectory=$latest.FullName
}
$dump=Join-Path $BackupDirectory 'computer_store_dev.sql'
$sha=(Get-FileHash -LiteralPath $dump -Algorithm SHA256).Hash
$sidecar=(Get-Content -LiteralPath (Join-Path $BackupDirectory 'SHA256.txt') -Raw).Trim()
$report=Get-Content -LiteralPath (Join-Path $BackupDirectory 'rollout-result.txt') -Raw
$recorded=[regex]::Match($report,'backup SHA-256 ([a-fA-F0-9]{64})').Groups[1].Value
if ($sha -ine $sidecar -or $sha -ine $recorded -or $report -notmatch 'restore ALL table fingerprints MATCH') { throw 'Backup SHA or prior restore evidence mismatch; stop.' }
# Parse ONLY permission metadata, never app_user/password_hash or business data.
$roles=@{}; $permissions=@{}; $backupPairs=@(); $history=@()
foreach ($line in [IO.File]::ReadLines($dump)) {
    if ($line.StartsWith('INSERT INTO `app_role` VALUES ')) {
        foreach ($m in [regex]::Matches($line,"\((\d+),'([A-Z_]+)'")) { $roles[$m.Groups[1].Value]=$m.Groups[2].Value }
    } elseif ($line.StartsWith('INSERT INTO `permission` VALUES ')) {
        foreach ($m in [regex]::Matches($line,"\((\d+),'([A-Z_]+)'")) { $permissions[$m.Groups[1].Value]=$m.Groups[2].Value }
    } elseif ($line.StartsWith('INSERT INTO `role_permission` VALUES ')) {
        foreach ($m in [regex]::Matches($line,'\((\d+),(\d+),(\d+),')) { $backupPairs+=($roles[$m.Groups[2].Value]+':'+$permissions[$m.Groups[3].Value]) }
    } elseif ($line.StartsWith('INSERT INTO `flyway_schema_history` VALUES ')) {
        foreach ($m in [regex]::Matches($line,"\(\d+,'(\d+)','[^']*','[^']*','[^']*',(-?\d+),'[^']*','[^']*',\d+,([01])\)")) {
            $history+=[pscustomobject]@{version=$m.Groups[1].Value;checksum=[int]$m.Groups[2].Value;success=[int]$m.Groups[3].Value}
        }
    }
}
if ($roles.Count -ne 4 -or $history.Count -ne 18 -or !$permissions.Count -or !$backupPairs.Count -or @($backupPairs | Where-Object {$_ -notmatch '^[A-Z_]+:[A-Z_]+$'}).Count) { throw 'Unsupported backup metadata layout; do not infer database state.' }
$targetPairs=@(Get-Content (Join-Path $repo 'backend\src\main\resources\operations\runtime\v1\v19-grants.tsv') | ForEach-Object {$_ -replace "`t",':'})
$codes=@($targetPairs | ForEach-Object {($_ -split ':')[1]} | Sort-Object -Unique)
if ($targetPairs.Count -ne 17 -or $codes.Count -ne 11 -or @($codes | Where-Object {$_ -notmatch '^[A-Z_]+$'}).Count) { throw 'Invalid frozen manifest.' }
$beforeTarget=@($backupPairs | Where-Object {($_ -split ':')[1] -in $codes} | Sort-Object)
$beforeCodes=@($permissions.Values | Where-Object {$_ -in $codes} | Sort-Object)
Write-Output ([pscustomobject]@{BackupSHA256='PASS';PriorIsolatedRestore='PASS (existing evidence)';BackupHistoryRows=$history.Count;BackupPermissionCount=$permissions.Count;BackupGrantCount=$backupPairs.Count;BackupTargetCodes=$beforeCodes.Count;BackupTargetPairs=$beforeTarget.Count})
if ($BackupOnly) { return }
$client=Join-Path $MysqlHome 'bin\mysql.exe'; if (!(Test-Path -LiteralPath $client)) { throw 'mysql.exe missing; specify -MysqlHome.' }
$codeSql=($codes | ForEach-Object {"'$_'"}) -join ','
$sql=@"
SET SESSION time_zone='+00:00';
START TRANSACTION READ ONLY;
SELECT JSON_OBJECT(
 'database',DATABASE(),'port',@@port,'mysql',VERSION(),
 'history',(SELECT JSON_ARRAYAGG(JSON_OBJECT('version',version,'checksum',checksum,'success',CAST(success AS UNSIGNED))) FROM flyway_schema_history),
 'permissionCount',(SELECT COUNT(*) FROM permission),
 'targetCodes',(SELECT JSON_ARRAYAGG(code) FROM permission WHERE code IN ($codeSql)),
 'grants',(SELECT JSON_ARRAYAGG(CONCAT(r.code,':',p.code)) FROM role_permission rp JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id)
);
ROLLBACK;
"@
$previousPwd=$env:MYSQL_PWD; $previousLogin=$env:MYSQL_TEST_LOGIN_FILE; $secret=$null; $username=$null
try {
    $username=Read-Host 'MySQL username (read-only inspection, no migration)'
    $secret=Read-Host 'MySQL password' -AsSecureString
    if ([string]::IsNullOrWhiteSpace($username) -or !$secret -or !$secret.Length) { throw 'Credentials required.' }
    $env:MYSQL_PWD=[System.Net.NetworkCredential]::new('', $secret).Password
    $env:MYSQL_TEST_LOGIN_FILE=Join-Path $env:TEMP ('csm-unused-login-'+[guid]::NewGuid().ToString('N'))
    try { $raw=& $client '--no-defaults' '--protocol=TCP' '--host=127.0.0.1' '--port=3306' ('--user='+$username) '--database=computer_store_dev' '--default-character-set=utf8mb4' '--batch' '--raw' '--skip-column-names' ('--execute='+$sql) 2>$null; $exitCode=$LASTEXITCODE } catch { throw 'Read-only MySQL inspection failed; raw credential-bearing errors suppressed.' }
    if ($exitCode -ne 0) { throw 'Read-only MySQL inspection failed; check tools, connection and SELECT privileges.' }
    $live=($raw -join "`n") | ConvertFrom-Json
    if ($live.database -ne 'computer_store_dev' -or $live.port -ne 3306 -or $live.mysql -notlike '8.0.*') { throw 'Unexpected actual database target.' }
    Get-V19LiveSummary $live $history $backupPairs $codes $targetPairs $beforeCodes
} finally {
    [Environment]::SetEnvironmentVariable('MYSQL_PWD',$previousPwd,'Process');[Environment]::SetEnvironmentVariable('MYSQL_TEST_LOGIN_FILE',$previousLogin,'Process')
    if ($secret) { $secret.Dispose() }; $secret=$null; $username=$null; $raw=$null
}
