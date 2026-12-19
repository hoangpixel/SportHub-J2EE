[CmdletBinding()]
param(
    [Parameter(Mandatory)][ValidateRange(1,65535)][int]$Port,
    [Parameter(Mandatory)][ValidatePattern('^(?![Rr][Oo][Oo][Tt]$)[A-Za-z][A-Za-z0-9_]{2,31}$')][string]$Username
)
$ErrorActionPreference='Stop'
$repoPath=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$keys=@('LOCAL_V12_STARTUP_TEST','DB_AUTO_MIGRATE_V11','LOCAL_V11_WORKFLOW_ENABLED','DEMO_ACCOUNTS_ENABLED','DB_URL','DB_USERNAME','DB_PASSWORD','JWT_SECRET')
$previous=@{}
foreach($key in $keys){$previous[$key]=[Environment]::GetEnvironmentVariable($key,'Process')}
$privatePassword=$null;$privatePointer=[IntPtr]::Zero
try {
    $env:LOCAL_V12_STARTUP_TEST='true';$env:DB_AUTO_MIGRATE_V11='false';$env:LOCAL_V11_WORKFLOW_ENABLED='false';$env:DEMO_ACCOUNTS_ENABLED='false'
    $env:DB_URL="jdbc:mysql://127.0.0.1:$Port/sporthub_dev_v12_startup_test?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true"
    $env:DB_USERNAME=$Username
    $privatePassword=Read-Host 'Private password for the dedicated V12 startup-test account' -AsSecureString
    $privatePointer=[Runtime.InteropServices.Marshal]::SecureStringToBSTR($privatePassword)
    $env:DB_PASSWORD=[Runtime.InteropServices.Marshal]::PtrToStringBSTR($privatePointer)
    $jwtBytes=New-Object byte[] 32;$rng=[Security.Cryptography.RandomNumberGenerator]::Create()
    try{$rng.GetBytes($jwtBytes)}finally{$rng.Dispose()}
    $env:JWT_SECRET=[Convert]::ToBase64String($jwtBytes)
    $startup='--spring.profiles.active=dev --spring.flyway.target=12 --sporthub.team.membership.enabled=false --sporthub.team.membership.rollout-approved=false --sporthub.workflow.v2.local-v11-enabled=false --sporthub.tournament.start.local-v11-enabled=false --sporthub.workflow.v2.enabled=false --sporthub.workflow.v2.rollout-approved=false --sporthub.tournament.start.rollout-approved=false --sporthub.tournament.results.enabled=false --sporthub.tournament.results.rollout-approved=false --sporthub.tournament.registration.enabled=false --sporthub.rank.seasons.enabled=false --sporthub.rank.seasons.rollout-approved=false --sporthub.development-demo.enabled=false --app.demo-accounts.enabled=false --azure.storage.connection-string= --security.password-reset.enabled=false --notifications.support-email.enabled=false'
    Push-Location (Join-Path $repoPath 'sporthub-api')
    try {
        [void](Get-Command mvn -ErrorAction Stop)
        $saved=$ErrorActionPreference
        try{$ErrorActionPreference='Continue';$LASTEXITCODE=$null;& mvn spring-boot:run "-Dspring-boot.run.arguments=$startup";$result=$LASTEXITCODE}finally{$ErrorActionPreference=$saved}
        if($null -eq $result -or $result -ne 0){throw 'V12_STARTUP_FAILED_STOP_WITHOUT_RETRY; retain sanitized startup diagnostics; do not repair/retry a partial installation'}
    } finally {Pop-Location}
} finally {
    if($privatePointer -ne [IntPtr]::Zero){[Runtime.InteropServices.Marshal]::ZeroFreeBSTR($privatePointer)}
    if($null -ne $privatePassword){$privatePassword.Dispose()}
    foreach($key in $keys){[Environment]::SetEnvironmentVariable($key,$previous[$key],'Process')}
}
