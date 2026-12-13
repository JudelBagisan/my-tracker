[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateRange(1, 2100000000)]
    [int]$BuildNumber,
    [switch]$Candidate,
    [switch]$Diagnostics
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$jdkRoot = Join-Path $projectRoot '.tools/java/jdk-17.0.17+10'
$sdkRoot = Join-Path $projectRoot '.tools/android-sdk'
$keystorePath = Join-Path $projectRoot '.signing/my-tracker-test.p12'
$passwordPath = Join-Path $projectRoot '.signing/test-keystore-password.txt'
$signerPath = Join-Path $sdkRoot 'build-tools/35.0.0/apksigner.bat'

foreach ($requiredPath in @((Join-Path $jdkRoot 'bin/java.exe'), $signerPath, $keystorePath, $passwordPath)) {
    if (-not (Test-Path -LiteralPath $requiredPath)) {
        throw "Required local build file is missing: $requiredPath. See docs/local-build.md."
    }
}

$buildEnvironment = @{
    JAVA_HOME = $jdkRoot
    ANDROID_HOME = $sdkRoot
    GRADLE_USER_HOME = (Join-Path $projectRoot '.tools/gradle-cache')
    TEST_KEYSTORE_FILE = $keystorePath
    TEST_KEYSTORE_PASSWORD = ([IO.File]::ReadAllText($passwordPath).Trim())
    BUILD_NUMBER = $BuildNumber.ToString()
    REQUIRE_AUTH_CONFIG = 'true'
}
$previousEnvironment = @{}
foreach ($name in $buildEnvironment.Keys) {
    $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}

Push-Location -LiteralPath $projectRoot
try {
    foreach ($name in $buildEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $buildEnvironment[$name], 'Process')
    }

    $gradleArguments = @(
        '--no-daemon', '--max-workers=2', '-Pkotlin.compiler.execution.strategy=in-process',
        '-Dorg.gradle.internal.http.connectionTimeout=30000',
        '-Dorg.gradle.internal.http.socketTimeout=30000',
        ':app:lintDebug', ':app:testDebugUnitTest'
    )
    if ($Candidate) { $gradleArguments += @(':app:lintCandidate', ':app:assembleCandidate') }
    else { $gradleArguments += ':app:assembleDebug' }
    if ($Diagnostics) { $gradleArguments += '--info' }
    & .\gradlew.bat @gradleArguments
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed with exit code $LASTEXITCODE." }

    $variant = if ($Candidate) { 'candidate' } else { 'debug' }
    $label = if ($Candidate) { 'rc' } else { 'dev' }
    $apkSource = Join-Path $projectRoot "app/build/outputs/apk/$variant/app-$variant.apk"
    $signature = & $signerPath verify --verbose --print-certs $apkSource
    if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }
    Write-Output $signature
    if ($Candidate) {
        # Pin the certificate used by the installed development builds, including build 18.
        $fingerprint = '780215032ee21d8e3711de9505eee134260f5a9e72bc50a715179cc48108c216'
        if ($signature -notcontains "Signer #1 certificate SHA-256 digest: $fingerprint") {
            throw 'Candidate signing identity differs from the development app.'
        }
        $aapt = Join-Path $sdkRoot 'build-tools/35.0.0/aapt.exe'
        $manifest = & $aapt dump badging $apkSource
        if ($LASTEXITCODE -ne 0 -or $manifest -contains 'application-debuggable' -or
            $manifest -notcontains "sdkVersion:'26'" -or $manifest -notcontains "targetSdkVersion:'36'" -or
            -not ($manifest -like "package: name='com.mytracker.app.dev' versionCode='$BuildNumber' versionName='0.1.$BuildNumber-rc'*")) {
            throw 'Unexpected review package, version, SDK or debug flags.'
        }
        Add-Type -AssemblyName System.IO.Compression.FileSystem
        $archive = [IO.Compression.ZipFile]::OpenRead($apkSource)
        try {
            foreach ($entry in $archive.Entries) {
                if ($entry.FullName -match '(?i)\.(p12|jks|keystore|pem|properties\.local)$|(^|/)(supabase\.local\.properties|test-keystore-password\.txt)$') {
                    throw 'A private configuration file was included in the APK.'
                }
                if ($entry.FullName -notmatch '^classes\d*\.dex$|^assets/|^res/raw/|^resources\.arsc$') { continue }
                $reader = [IO.StreamReader]::new($entry.Open(), [Text.Encoding]::ASCII)
                try { $body = $reader.ReadToEnd() } finally { $reader.Dispose() }
                if ($body.Contains($env:TEST_KEYSTORE_PASSWORD) -or
                    $body -cmatch 'sb_secret_[A-Za-z0-9_-]{12,}|-----BEGIN (RSA |EC )?PRIVATE KEY-----|postgres(ql)?://[^/\s]+:[^/\s]+@') {
                    throw 'Possible embedded secret. Inspect the local build before distribution.'
                }
            }
        } finally { $archive.Dispose() }
        Write-Output 'Review package, version, SDK, debug flag, development certificate and credential checks passed.'
    }

    $deliveryDirectory = Join-Path $projectRoot 'dist'
    New-Item -ItemType Directory -Path $deliveryDirectory -Force | Out-Null
    $apkDestination = Join-Path $deliveryDirectory "my-tracker-$label-$BuildNumber.apk"
    Copy-Item -LiteralPath $apkSource -Destination $apkDestination
    $digest = (Get-FileHash -LiteralPath $apkDestination -Algorithm SHA256).Hash.ToLowerInvariant()
    $checksumFile = "$apkDestination.sha256"
    [IO.File]::WriteAllText($checksumFile, "$digest  $([IO.Path]::GetFileName($apkDestination))`n")
    Write-Output "Installable APK: $apkDestination"
    Write-Output "Checksum file: $checksumFile"
} finally {
    foreach ($name in $previousEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
    }
    Pop-Location
}
