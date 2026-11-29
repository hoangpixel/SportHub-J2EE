param(
    [ValidateSet('Bootstrap', 'Verify', 'Serve')]
    [string]$Mode = 'Verify',
    [string]$JavaHome = $env:JAVA_HOME,
    [string]$BuildDirectory = 'target',
    [string]$SessionFile = 'target/mysql-test-session.json'
)

$ErrorActionPreference = 'Stop'
$api = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\sporthub-api'))
Push-Location -LiteralPath $api
try {
    $java = if ($JavaHome) { Join-Path $JavaHome 'bin\java.exe' } else { 'java' }
    $buildPath = [IO.Path]::GetFullPath((Join-Path $api $BuildDirectory))
    if (!$buildPath.StartsWith($api + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'BuildDirectory must be inside sporthub-api.'
    }
    $jar = Join-Path $buildPath 'sporthub-api-0.0.1-SNAPSHOT.jar'
    if (!(Test-Path -LiteralPath $jar) -or !(Test-Path -LiteralPath (Join-Path $buildPath 'test-classes\com\sporthub\integration\MysqlTestEnvironment.class'))) {
        throw 'Run mvn package first; test classes and the packaged runtime are required.'
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $fingerprint = (Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash
    $libs = Join-Path $buildPath ("mysql-test-libs\" + $fingerprint)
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
    $classpath = "$buildPath\test-classes;$buildPath\classes;$libs\*"
    switch ($Mode) {
        'Bootstrap' { & $java "-Dsporthub.mysql-test.session=$SessionFile" -cp $classpath com.sporthub.integration.MysqlTestEnvironment }
        'Verify' { & $java "-Dsporthub.mysql-test.session=$SessionFile" -cp $classpath com.sporthub.integration.MysqlTestEnvironment --verify }
        'Serve' {
            # Only fixtures belong on this runtime classpath. Test @Configuration classes
            # from other modules must never be discovered by the application's scan.
            $browserClasses = Join-Path $buildPath 'mysql-browser-classes'
            $fixtureClasses = Join-Path $browserClasses 'com\sporthub\integration'
            New-Item -ItemType Directory -Force -Path $fixtureClasses | Out-Null
            Get-ChildItem -LiteralPath (Join-Path $buildPath 'test-classes\com\sporthub\integration') -Filter '*.class' |
                Where-Object { $_.Name -match '^(MysqlTestEnvironment|J2eeMysqlBrowserServer|J2eeBookingFixtures)(\$|\.class)' } |
                Copy-Item -Destination $fixtureClasses
            Copy-Item -LiteralPath (Join-Path $buildPath 'test-classes\application.properties') -Destination $browserClasses
            & $java "-Dsporthub.mysql-test.session=$SessionFile" -cp "$browserClasses;$buildPath\classes;$libs\*" com.sporthub.integration.J2eeMysqlBrowserServer
        }
    }
    if ($LASTEXITCODE -ne 0) { throw "MySQL test command failed (exit $LASTEXITCODE); inspect the specific error." }
} finally { Pop-Location }
