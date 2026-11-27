# Creates local development TLS material outside Git. Requires Windows and JDK 21.
[CmdletBinding()]
param(
    [string]$TlsDirectory = (Join-Path $env:USERPROFILE '.classpulse-tls'),
    [string]$JavaHome = $env:JAVA_HOME
)

& {
    param($TlsDirectory, $JavaHome, $ScriptDirectory)
    $ErrorActionPreference = 'Stop'

    if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT) {
        throw 'This helper uses Windows DPAPI. Use the documented keytool commands on other platforms.'
    }
    if ([string]::IsNullOrWhiteSpace($JavaHome)) {
        $JavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'User')
    }
    if ([string]::IsNullOrWhiteSpace($JavaHome)) {
        $JavaHome = [Environment]::GetEnvironmentVariable('JAVA_HOME', 'Machine')
    }
    if ([string]::IsNullOrWhiteSpace($JavaHome)) {
        throw 'Select JDK 21 with JAVA_HOME or pass -JavaHome pointing to its installation directory.'
    }
    $releaseFile = Join-Path $JavaHome 'release'
    $keytool = Join-Path $JavaHome 'bin/keytool.exe'
    if (!(Test-Path -LiteralPath $keytool -PathType Leaf) -or
        !(Test-Path -LiteralPath $releaseFile -PathType Leaf) -or
        !(Select-String -LiteralPath $releaseFile -Pattern '^JAVA_VERSION="21[."]' -Quiet)) {
        throw 'Select JDK 21 with JAVA_HOME or pass -JavaHome pointing to its installation directory.'
    }

    $TlsDirectory = [IO.Path]::GetFullPath($TlsDirectory)
    $repositoryDirectory = (Resolve-Path -LiteralPath (Join-Path $ScriptDirectory '../../../../../..')).ProviderPath
    if ($TlsDirectory.Equals($repositoryDirectory, [StringComparison]::OrdinalIgnoreCase) -or
        $TlsDirectory.StartsWith($repositoryDirectory + [IO.Path]::DirectorySeparatorChar,
            [StringComparison]::OrdinalIgnoreCase)) {
        throw 'TLS material must be generated outside this repository.'
    }

    $serverStore = Join-Path $TlsDirectory 'feedback-server.p12'
    $certificate = Join-Path $TlsDirectory 'feedback-server.crt'
    $caCertificate = Join-Path $TlsDirectory 'feedback-ca.crt'
    $clientStore = Join-Path $TlsDirectory 'feedback-client-truststore.p12'
    $serverPasswordFile = Join-Path $TlsDirectory 'server-password.dpapi'
    $clientPasswordFile = Join-Path $TlsDirectory 'client-password.dpapi'
    $expectedFiles = @($serverStore, $certificate, $caCertificate, $clientStore,
        $serverPasswordFile, $clientPasswordFile)
    $existingFiles = @($expectedFiles | Where-Object { Test-Path -LiteralPath $_ })
    if ($existingFiles.Count -eq $expectedFiles.Count) {
        Write-Host "TLS setup already exists at $TlsDirectory; no files were changed."
        Write-Host 'Load it with Use-DevelopmentTls.ps1 and run VerifyDevelopmentTls.java to verify it.'
        return
    }
    if ($existingFiles.Count -gt 0 -or
        ((Test-Path -LiteralPath $TlsDirectory) -and
            @(Get-ChildItem -LiteralPath $TlsDirectory -Force).Count -gt 0)) {
        throw 'The destination contains existing or incomplete setup files. Restore them or choose a new empty -TlsDirectory; nothing was overwritten.'
    }

    New-Item -ItemType Directory -Path $TlsDirectory -Force | Out-Null
    # Only this Windows account and SYSTEM inherit access to the private material.
    $directorySecurity = [Security.AccessControl.DirectorySecurity]::new()
    $directorySecurity.SetAccessRuleProtection($true, $false)
    $currentIdentity = [Security.Principal.WindowsIdentity]::GetCurrent()
    $directorySecurity.SetOwner($currentIdentity.User)
    foreach ($identity in @($currentIdentity.User, [Security.Principal.SecurityIdentifier]::new('S-1-5-18'))) {
        $accessRule = [Security.AccessControl.FileSystemAccessRule]::new(
            $identity, 'FullControl', 'ContainerInherit,ObjectInherit', 'None', 'Allow')
        $directorySecurity.AddAccessRule($accessRule)
    }
    Set-Acl -LiteralPath $TlsDirectory -AclObject $directorySecurity

    function New-TlsPassword {
        $randomBytes = New-Object byte[] 32
        $randomGenerator = [Security.Cryptography.RandomNumberGenerator]::Create()
        try {
            $randomGenerator.GetBytes($randomBytes)
            return (ConvertTo-SecureString ([Convert]::ToBase64String($randomBytes)) -AsPlainText -Force)
        } finally {
            [Array]::Clear($randomBytes, 0, $randomBytes.Length)
            $randomGenerator.Dispose()
        }
    }

    function Invoke-TlsKeytool {
        param([string[]]$KeytoolArguments)
        & $keytool @KeytoolArguments
        if ($LASTEXITCODE -ne 0) {
            throw "keytool $($KeytoolArguments[0]) failed with exit code $LASTEXITCODE. Existing generated files were preserved for inspection."
        }
    }

    $previousServerPassword = [Environment]::GetEnvironmentVariable('CLASSPULSE_SETUP_SERVER_PASSWORD', 'Process')
    $previousClientPassword = [Environment]::GetEnvironmentVariable('CLASSPULSE_SETUP_CLIENT_PASSWORD', 'Process')
    $serverPassword = New-TlsPassword
    $clientPassword = New-TlsPassword
    try {
        # With no explicit encryption key, Windows DPAPI protects these for this account.
        $serverPassword | ConvertFrom-SecureString | Set-Content -LiteralPath $serverPasswordFile -Encoding ASCII
        $clientPassword | ConvertFrom-SecureString | Set-Content -LiteralPath $clientPasswordFile -Encoding ASCII
        $env:CLASSPULSE_SETUP_SERVER_PASSWORD = [Net.NetworkCredential]::new('', $serverPassword).Password
        $env:CLASSPULSE_SETUP_CLIENT_PASSWORD = [Net.NetworkCredential]::new('', $clientPassword).Password

        Invoke-TlsKeytool -KeytoolArguments @('-genkeypair', '-alias', 'classpulse-development-ca', '-keyalg', 'RSA',
            '-keysize', '3072', '-sigalg', 'SHA256withRSA', '-storetype', 'PKCS12',
            '-keystore', $serverStore, '-storepass:env', 'CLASSPULSE_SETUP_SERVER_PASSWORD',
            '-keypass:env', 'CLASSPULSE_SETUP_SERVER_PASSWORD', '-validity', '3650',
            '-dname', 'CN=ClassPulse Development CA, OU=ClassPulse, O=Development',
            '-ext', 'BC=ca:true,pathlen:0', '-ext', 'KU=keyCertSign,cRLSign', '-noprompt')

        Invoke-TlsKeytool -KeytoolArguments @('-genkeypair', '-alias', 'feedback-server', '-keyalg', 'RSA',
            '-keysize', '3072', '-sigalg', 'SHA256withRSA', '-storetype', 'PKCS12',
            '-keystore', $serverStore, '-storepass:env', 'CLASSPULSE_SETUP_SERVER_PASSWORD',
            '-keypass:env', 'CLASSPULSE_SETUP_SERVER_PASSWORD', '-validity', '365',
            '-dname', 'CN=localhost, OU=ClassPulse, O=Development',
            '-signer', 'classpulse-development-ca',
            '-signerkeypass:env', 'CLASSPULSE_SETUP_SERVER_PASSWORD',
            '-ext', 'SAN=dns:localhost,ip:127.0.0.1', '-ext', 'EKU=serverAuth',
            '-ext', 'KU=digitalSignature,keyEncipherment', '-ext', 'BC=ca:false', '-noprompt')

        Invoke-TlsKeytool -KeytoolArguments @('-exportcert', '-rfc', '-alias', 'feedback-server',
            '-storetype', 'PKCS12', '-keystore', $serverStore,
            '-storepass:env', 'CLASSPULSE_SETUP_SERVER_PASSWORD', '-file', $certificate)

        Invoke-TlsKeytool -KeytoolArguments @('-exportcert', '-rfc', '-alias', 'classpulse-development-ca',
            '-storetype', 'PKCS12', '-keystore', $serverStore,
            '-storepass:env', 'CLASSPULSE_SETUP_SERVER_PASSWORD', '-file', $caCertificate)

        # Trust only the freshly generated CA certificate, never the server's private identity.
        Invoke-TlsKeytool -KeytoolArguments @('-importcert', '-noprompt', '-alias', 'classpulse-development-ca',
            '-storetype', 'PKCS12', '-keystore', $clientStore,
            '-storepass:env', 'CLASSPULSE_SETUP_CLIENT_PASSWORD', '-file', $caCertificate)

        # The server keeps the signed chain but not the CA private key.
        Invoke-TlsKeytool -KeytoolArguments @('-delete', '-alias', 'classpulse-development-ca',
            '-storetype', 'PKCS12', '-keystore', $serverStore,
            '-storepass:env', 'CLASSPULSE_SETUP_SERVER_PASSWORD')

        Write-Host "Development TLS setup created at $TlsDirectory"
        Write-Host 'Server: feedback-server.p12 (server private key and CA-signed certificate chain)'
        Write-Host 'Client: feedback-client-truststore.p12 (public CA certificate only)'
        Write-Host 'Public certificates: feedback-server.crt and feedback-ca.crt.'
        Write-Host 'The server certificate is valid for localhost and 127.0.0.1.'
        Write-Host 'Separate random passwords are saved encrypted with Windows DPAPI; passwords were not printed.'
    } finally {
        [Environment]::SetEnvironmentVariable('CLASSPULSE_SETUP_SERVER_PASSWORD', $previousServerPassword, 'Process')
        [Environment]::SetEnvironmentVariable('CLASSPULSE_SETUP_CLIENT_PASSWORD', $previousClientPassword, 'Process')
        $serverPassword.Dispose()
        $clientPassword.Dispose()
        $currentIdentity.Dispose()
    }
} $TlsDirectory $JavaHome $PSScriptRoot
