function Invoke-V12MavenProcess {
    [CmdletBinding()]
    param([Parameter(Mandatory)][string]$Executable,[Parameter(Mandatory)][string[]]$Arguments,
          [Parameter(Mandatory)][string]$Log,[Parameter(Mandatory)][string]$WorkingDirectory)
    # Non-secret, structured arguments only. cmd is required to run Maven's Windows batch launcher.
    foreach($value in @($Executable)+$Arguments){if($value -match '["%!&|<>^\r\n]'){throw 'UNSAFE_MAVEN_PROCESS_ARGUMENT'}}
    $quoted=@($Executable)+$Arguments | ForEach-Object { '"'+$_+'"' }
    $command='"'+($quoted -join ' ')+'"'
    $process=Start-Process -FilePath $env:ComSpec -ArgumentList @('/d','/s','/c',$command) -WorkingDirectory $WorkingDirectory -WindowStyle Hidden -PassThru -RedirectStandardOutput $Log -RedirectStandardError "$Log.stderr"
    # Retain the process handle before waiting: authoritative native exit, independent of LASTEXITCODE scopes.
    $handle=$process.Handle
    $process.WaitForExit()
    $exitCode=$process.ExitCode
    if($null -eq $exitCode){throw 'MAVEN_NATIVE_EXIT_UNAVAILABLE_STOP_WITHOUT_RETRY'}
    [IO.File]::WriteAllText("$Log.exit",[string]$exitCode)
    return [int]$exitCode
}
