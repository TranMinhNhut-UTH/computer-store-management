param([switch]$Apply,[switch]$Resume,[string]$Prefix='UATV1',[string]$MysqlHome='C:\Program Files\MySQL\MySQL Server 8.0')
. (Join-Path $PSScriptRoot '..\dev\common.ps1')
$repo=Get-CsmRepository
if ($Prefix -cnotmatch '^[A-Z][A-Z0-9]{1,9}$') { throw 'Prefix must be 2-10 uppercase letters/digits.' }
$env:PYTHONDONTWRITEBYTECODE='1'
if (!$Apply) {
    & python (Join-Path $PSScriptRoot 'seed_uat.py') --prefix $Prefix
    if ($LASTEXITCODE -ne 0) { throw 'Dry-run validation failed.' }; return
}
$state=Join-Path $env:LOCALAPPDATA ('CSM-UAT\'+$Prefix)
$cp=Get-CsmRuntimeClasspath $repo
$secret=$null; $previous=@{}; $environmentChanged=$false
try {
    & python (Join-Path $PSScriptRoot 'seed_uat.py') --prefix $Prefix --check-target
    if ($LASTEXITCODE -ne 0) { throw 'Start the development backend using scripts/dev/start-backend.ps1 first.' }
    foreach ($key in @('DB_URL','DB_USERNAME','DB_PASSWORD','CSM_MYSQL_HOME')) { $previous[$key]=[Environment]::GetEnvironmentVariable($key,'Process') }
    $environmentChanged=$true
    $env:DB_URL='jdbc:mysql://127.0.0.1:3306/computer_store_dev'
    $dbUser=Read-Host 'MySQL username for read-only checks and post-V21 backup'
    $env:DB_USERNAME=$dbUser
    $secret=Read-Host 'MySQL password' -AsSecureString
    if ([string]::IsNullOrWhiteSpace($env:DB_USERNAME) -or !$secret -or $secret.Length -eq 0) { throw 'Credentials required.' }
    $env:DB_PASSWORD=[System.Net.NetworkCredential]::new('', $secret).Password
    $env:CSM_MYSQL_HOME=$MysqlHome
    Invoke-CsmDatabaseGuard $repo $cp 'backup' $state $Prefix
    Remove-Item Env:DB_PASSWORD,Env:DB_USERNAME,Env:DB_URL -ErrorAction SilentlyContinue
    $arguments=@((Join-Path $PSScriptRoot 'seed_uat.py'),'--prefix',$Prefix,'--apply')
    if ($Resume) { $arguments+='--resume' }
    & python @arguments
    $seedExit=$LASTEXITCODE
    $env:DB_URL='jdbc:mysql://127.0.0.1:3306/computer_store_dev'
    $env:DB_USERNAME=$dbUser
    $env:DB_PASSWORD=[System.Net.NetworkCredential]::new('', $secret).Password
    Invoke-CsmDatabaseGuard $repo $cp 'preserve' $state $Prefix
    if ($seedExit -ne 0) { throw 'Seed stopped. Inspect sanitized manifest/report; do not blindly retry.' }
} finally {
    if ($environmentChanged) {
        Remove-Item Env:DB_PASSWORD,Env:DB_USERNAME,Env:DB_URL,Env:CSM_MYSQL_HOME -ErrorAction SilentlyContinue
        foreach ($name in $previous.Keys) { if ($null -ne $previous[$name]) { [Environment]::SetEnvironmentVariable($name,$previous[$name],'Process') } }
    }
    if ($secret) { $secret.Dispose() }; $secret=$null; $previous.Clear()
}
