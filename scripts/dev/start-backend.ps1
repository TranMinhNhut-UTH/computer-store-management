param([switch]$Build)
. (Join-Path $PSScriptRoot 'common.ps1')
$repo=Get-CsmRepository
$secret=$null; $process=$null; $attestation=$null; $previous=@{}; $environmentChanged=$false
try {
    if (Get-NetTCPConnection -State Listen -LocalPort 8080 -ErrorAction SilentlyContinue) { throw 'Port 8080 is in use; stop the intended old backend first.' }
    if ($Build) {
        Push-Location (Join-Path $repo 'backend')
        try { & .\mvnw.cmd -B package; if ($LASTEXITCODE -ne 0) { throw 'Backend package failed.' } } finally { Pop-Location }
    }
    $jar=Join-Path $repo 'backend\target\computer-store-backend-0.0.1-SNAPSHOT.jar'
    if (!(Test-Path -LiteralPath $jar)) { throw 'Build current source first: scripts/dev/start-backend.ps1 -Build' }
    $cp=Get-CsmRuntimeClasspath $repo
    $environmentChanged=$true
    foreach ($item in @(Get-ChildItem Env: | Where-Object { $_.Name -match '^(DB_|SPRING_|CSM_)' -or $_.Name -in @('JAVA_TOOL_OPTIONS','JDK_JAVA_OPTIONS','_JAVA_OPTIONS') })) {
        $previous[$item.Name]=$item.Value; Remove-Item ('Env:'+$item.Name)
    }
    $env:DB_URL='jdbc:mysql://127.0.0.1:3306/computer_store_dev'
    $env:DB_USERNAME=Read-Host 'Local MySQL username'
    $secret=Read-Host 'Local MySQL password' -AsSecureString
    if ([string]::IsNullOrWhiteSpace($env:DB_USERNAME) -or !$secret -or $secret.Length -eq 0) { throw 'MySQL credentials required.' }
    $env:DB_PASSWORD=[System.Net.NetworkCredential]::new('', $secret).Password
    Invoke-CsmDatabaseGuard $repo $cp 'check' '' ''
    $java=Get-CsmJavaExecutable
    $arguments=@('-jar',('"'+$jar+'"'),'--spring.config.location=classpath:/application.properties',
      '--spring.datasource.url=jdbc:mysql://127.0.0.1:3306/computer_store_dev',
      '--spring.flyway.enabled=false','--spring.jpa.hibernate.ddl-auto=validate','--server.address=127.0.0.1','--server.port=8080',
      '--csm.staff-management.enabled=true','--csm.payment.enabled=true','--csm.revenue-reports.enabled=true','--csm.inventory-workflows.enabled=true')
    $process=Start-Process -FilePath $java -ArgumentList $arguments -WorkingDirectory (Join-Path $repo 'backend') -NoNewWindow -PassThru
    $state=Join-Path $env:LOCALAPPDATA 'CSM-Development'
    New-Item -ItemType Directory -Path $state -Force | Out-Null
    $attestation=Join-Path $state 'backend.json'
    @{pid=$process.Id;repo=$repo;jar=$jar;jarSha256=(Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash;url='http://127.0.0.1:8080';databaseUrl=$env:DB_URL;launcherSha256=(Get-FileHash -LiteralPath $PSCommandPath -Algorithm SHA256).Hash} | ConvertTo-Json | Set-Content -LiteralPath $attestation -Encoding UTF8
    Write-Host 'Development/UAT: http://127.0.0.1:8080 ; V1-V21 checked; four local gates enabled. Ctrl+C stops this backend.'
    $process.WaitForExit()
    if ($process.ExitCode -ne 0) { throw 'Backend exited with an error; inspect its terminal output.' }
} finally {
    if ($process -and !$process.HasExited) { Stop-Process -Id $process.Id -ErrorAction SilentlyContinue }
    if ($process -and $attestation -and (Test-Path -LiteralPath $attestation)) {
        $current=Get-Content -LiteralPath $attestation -Raw | ConvertFrom-Json
        if ($current.pid -eq $process.Id) { Remove-Item -LiteralPath $attestation }
    }
    if ($environmentChanged) {
        Get-ChildItem Env: | Where-Object { $_.Name -match '^(DB_|SPRING_|CSM_)' } | ForEach-Object { Remove-Item ('Env:'+$_.Name) }
        foreach ($name in $previous.Keys) { [Environment]::SetEnvironmentVariable($name,$previous[$name],'Process') }
    }
    if ($secret) { $secret.Dispose() }; $secret=$null; $previous.Clear()
}
