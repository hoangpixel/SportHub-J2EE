param(
    [ValidateSet('Bootstrap', 'Verify', 'Serve')]
    [string]$Mode = 'Verify',
    [string]$JavaHome = $env:JAVA_HOME
)

$ErrorActionPreference = 'Stop'
$api = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\sporthub-api'))
Push-Location -LiteralPath $api
try {
    $java = if ($JavaHome) { Join-Path $JavaHome 'bin\java.exe' } else { 'java' }
    $jar = Join-Path $api 'target\sporthub-api-0.0.1-SNAPSHOT.jar'
    if (!(Test-Path -LiteralPath $jar) -or !(Test-Path -LiteralPath 'target\test-classes\com\sporthub\integration\MysqlTestEnvironment.class')) {
        throw 'Run mvn package first; test classes and the packaged runtime are required.'
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $fingerprint = (Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash
    $libs = Join-Path $api ("target\mysql-test-libs\" + $fingerprint)
    New-Item -ItemType Directory -Force -Path $libs | Out-Null
    $zip = [IO.Compression.ZipFile]::OpenRead($jar)
    try {
        foreach ($entry in $zip.Entries) {
            if ($entry.FullName -match '^BOOT-INF/lib/[^/]+[.]jar$') {
                $destination = Join-Path $libs $entry.Name
                if (Test-Path -LiteralPath $destination) {
                    if ((Get-Item -LiteralPath $destination).Length -ne $entry.Length) {
                        throw 'Cached runtime jar is incomplete; inspect it manually before retrying.'
                    }
                } else {
                    [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $destination, $false)
                }
            }
        }
    } finally { $zip.Dispose() }
    $classpath = "target\test-classes;target\classes;$libs\*"
    switch ($Mode) {
        'Bootstrap' { & $java -cp $classpath com.sporthub.integration.MysqlTestEnvironment }
        'Verify' { & $java -cp $classpath com.sporthub.integration.MysqlTestEnvironment --verify }
        'Serve' { & $java -cp $classpath com.sporthub.integration.J2eeMysqlBrowserServer }
    }
    if ($LASTEXITCODE -ne 0) { throw "MySQL test command failed (exit $LASTEXITCODE); inspect the specific error." }
} finally { Pop-Location }
