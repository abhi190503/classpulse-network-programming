# Load local TLS settings into this PowerShell process. No secrets are printed.
[CmdletBinding()]
param(
    [string]$TlsDirectory = (Join-Path $env:USERPROFILE '.classpulse-tls')
)

& {
    param($TlsDirectory)
    $ErrorActionPreference = 'Stop'
    if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
        throw 'These password files require the Windows account and computer that created them.'
    }

    $TlsDirectory = [IO.Path]::GetFullPath($TlsDirectory)
    $serverStore = Join-Path $TlsDirectory 'feedback-server.p12'
    $clientStore = Join-Path $TlsDirectory 'feedback-client-truststore.p12'
    $serverPasswordFile = Join-Path $TlsDirectory 'server-password.dpapi'
    $clientPasswordFile = Join-Path $TlsDirectory 'client-password.dpapi'
    foreach ($requiredFile in @($serverStore, $clientStore, $serverPasswordFile, $clientPasswordFile)) {
        if (!(Test-Path -LiteralPath $requiredFile -PathType Leaf)) {
            throw "TLS setup file is missing: $requiredFile. Run Setup-DevelopmentTls.ps1 first."
        }
    }

    $serverPassword = $null
    $clientPassword = $null
    try {
        $serverPassword = (Get-Content -LiteralPath $serverPasswordFile -Raw).Trim() | ConvertTo-SecureString
        $clientPassword = (Get-Content -LiteralPath $clientPasswordFile -Raw).Trim() | ConvertTo-SecureString
        # Decrypt both before changing any environment variable, so a failure is atomic.
        $serverPasswordValue = [Net.NetworkCredential]::new('', $serverPassword).Password
        $clientPasswordValue = [Net.NetworkCredential]::new('', $clientPassword).Password
        $env:CLASSPULSE_TLS_KEYSTORE = $serverStore
        $env:CLASSPULSE_TLS_KEYSTORE_PASSWORD = $serverPasswordValue
        $env:CLASSPULSE_TLS_TRUSTSTORE = $clientStore
        $env:CLASSPULSE_TLS_TRUSTSTORE_PASSWORD = $clientPasswordValue
        Write-Host 'ClassPulse TLS environment loaded for this terminal. Passwords were not printed.'
    } finally {
        if ($serverPassword) { $serverPassword.Dispose() }
        if ($clientPassword) { $clientPassword.Dispose() }
        $serverPasswordValue = $null
        $clientPasswordValue = $null
    }
} $TlsDirectory
