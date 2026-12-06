[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateRange(1, 2100000000)]
    [int]$BuildNumber,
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
        ':app:lintDebug', ':app:testDebugUnitTest', ':app:assembleDebug'
    )
    if ($Diagnostics) { $gradleArguments += '--info' }
    & .\gradlew.bat @gradleArguments
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed with exit code $LASTEXITCODE." }

    $apkSource = Join-Path $projectRoot 'app/build/outputs/apk/debug/app-debug.apk'
    & $signerPath verify --verbose --print-certs $apkSource
    if ($LASTEXITCODE -ne 0) { throw 'APK signature verification failed.' }

    $deliveryDirectory = Join-Path $projectRoot 'dist'
    New-Item -ItemType Directory -Path $deliveryDirectory -Force | Out-Null
    $apkDestination = Join-Path $deliveryDirectory "my-tracker-dev-$BuildNumber.apk"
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
