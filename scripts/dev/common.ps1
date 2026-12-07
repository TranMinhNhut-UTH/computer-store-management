$ErrorActionPreference='Stop'
function Get-CsmRepository { [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..')) }
function Get-CsmRuntimeClasspath([string]$Repo) {
    $file=Join-Path $Repo 'backend\target\dev-runtime-classpath.txt'
    if (!(Test-Path -LiteralPath $file) -or (Get-Item (Join-Path $Repo 'backend\pom.xml')).LastWriteTime -gt (Get-Item $file).LastWriteTime) {
        Push-Location (Join-Path $Repo 'backend')
        try {
            & .\mvnw.cmd -B dependency:build-classpath '-DincludeScope=runtime' '-Dmdep.outputFile=target/dev-runtime-classpath.txt' | Out-Host
            if ($LASTEXITCODE -ne 0) { throw 'Dependency resolution failed.' }
        } finally { Pop-Location }
    }
    (Get-Content -LiteralPath $file -Raw).Trim()
}
function Invoke-CsmDatabaseGuard([string]$Repo,[string]$Classpath,[string]$Mode,[string]$State,[string]$Prefix) {
    if ([string]::IsNullOrEmpty($State)) { $State='_' }
    if ([string]::IsNullOrEmpty($Prefix)) { $Prefix='_' }
    & java -cp $Classpath (Join-Path $Repo 'scripts\dev\DevelopmentDatabase.java') $Mode $Repo $State $Prefix
    if ($LASTEXITCODE -ne 0) { throw 'Database guard stopped. No seed or implicit migration is permitted.' }
}

function Get-CsmJavaExecutable {
    $probeInfo=[System.Diagnostics.ProcessStartInfo]::new()
    $probeInfo.FileName=(Get-Command java -ErrorAction Stop).Source
    $probeInfo.Arguments='-XshowSettings:properties -version'
    $probeInfo.UseShellExecute=$false
    $probeInfo.RedirectStandardError=$true
    $probeInfo.RedirectStandardOutput=$true
    $probe=[System.Diagnostics.Process]::Start($probeInfo)
    try {
        $settings=$probe.StandardError.ReadToEnd()+$probe.StandardOutput.ReadToEnd()
        $probe.WaitForExit()
        if ($probe.ExitCode -ne 0) { throw 'Cannot inspect JDK installation.' }
        $javaHome=[regex]::Match($settings,'(?m)^\s*java.home = (.+)$').Groups[1].Value.Trim()
        $executable=Join-Path $javaHome 'bin\java.exe'
        if (!(Test-Path -LiteralPath $executable)) { throw 'Cannot locate actual JDK executable.' }
        return $executable
    } finally { $probe.Dispose() }
}
