# Windows PowerShell 5.1+ / PowerShell 7. Keep signing material outside source control.
[CmdletBinding()]
param(
    [string]$Jdk = $env:JAVA_HOME,
    [string]$BuildTools = $env:ANDROID_BUILD_TOOLS,
    [string]$AndroidJar = $env:ANDROID_JAR,
    [string]$Zxing = $env:ZXING_JAR,
    [string]$Keystore = $env:CODEX_MOBILE_KEYSTORE,
    [string]$KeyAlias = 'codexmobile',
    [switch]$Unsigned,
    [switch]$TestPackage
)
$ErrorActionPreference = 'Stop'
$root = $PSScriptRoot
$src = Join-Path $root 'android'
$tc = Join-Path $root 'toolchain'
if (!$Jdk) { $Jdk = (Get-ChildItem -LiteralPath (Join-Path $tc 'jdk') -Directory | Sort-Object Name -Descending | Select-Object -First 1).FullName }
if (!$BuildTools) { $BuildTools = Join-Path $tc 'bt\android-14' }
if (!$AndroidJar) { $AndroidJar = Join-Path $tc 'plat\android-34-ext12\android.jar' }
if (!$Zxing) { $Zxing = Join-Path $tc 'zxing-core.jar' }
if (!$Keystore) { $Keystore = Join-Path $src 'codex-mobile.keystore' }
$manifest = Join-Path $src 'AndroidManifest.xml'
$xml = [xml](Get-Content -Raw -LiteralPath $manifest -Encoding UTF8)
$release = $xml.manifest.versionName
if ($release -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$') { throw 'Expected semantic version in AndroidManifest.xml' }
$package = $xml.manifest.package
if ($TestPackage) { $package += '.qa' }
foreach ($item in @((Join-Path $Jdk 'bin\javac.exe'), (Join-Path $BuildTools 'd8.bat'), $AndroidJar, $Zxing)) {
    if (!(Test-Path -LiteralPath $item -PathType Leaf)) { throw "Missing build tool or dependency $item" }
}
if (!$Unsigned -and !(Test-Path -LiteralPath $Keystore -PathType Leaf)) { throw 'Specify -Keystore or use -Unsigned' }
function Invoke-AndroidBuildStep([string]$Program, [string[]]$Arguments) {
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Build step failed at $Program (exit $LASTEXITCODE)" }
}
function Read-LocalStorePassword {
    $secure = Read-Host 'Android signing password' -AsSecureString
    return [System.Net.NetworkCredential]::new('', $secure).Password
}
$originalJavaHome = $env:JAVA_HOME
$originalPassword = $env:CODEX_MOBILE_STORE_PASS
$env:JAVA_HOME = $Jdk
# A new directory for each invocation also prevents inclusion of stale classes.
$buildRoot = Join-Path $src 'build'
$work = Join-Path $buildRoot ('run-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work -Force | Out-Null
Push-Location -LiteralPath $work
try {
    New-Item -ItemType Directory -Path 'classes','gen','dex' | Out-Null
    $aapt = Join-Path $BuildTools 'aapt2.exe'
    Invoke-AndroidBuildStep $aapt @('compile','--dir',(Join-Path $src 'res'),'-o','res.zip')
    if ($TestPackage) {
        # A side-by-side QA install must also use a separate content-provider authority.
        $qaXml = (Get-Content -LiteralPath $manifest -Raw -Encoding UTF8).Replace('com.xiaoyu.codexmobile.captures', "$package.captures")
        $manifest = Join-Path $work 'AndroidManifest.xml'
        [IO.File]::WriteAllText($manifest, $qaXml, [Text.UTF8Encoding]::new($false))
    }
    $link = @('link','-o','base.apk','-I',$AndroidJar,'--manifest',$manifest,'--java','gen','res.zip','--auto-add-overlay')
    if ($TestPackage) { $link += @('--rename-manifest-package',$package) }
    Invoke-AndroidBuildStep $aapt $link
    $sources = @(Get-ChildItem -LiteralPath (Join-Path $src 'java'),'gen' -File -Recurse -Filter '*.java' | ForEach-Object { $_.FullName })
    Invoke-AndroidBuildStep (Join-Path $Jdk 'bin\javac.exe') (@('-encoding','UTF-8','-source','8','-target','8','-classpath',"$AndroidJar;$Zxing",'-d','classes') + $sources)
    $jar = Join-Path $Jdk 'bin\jar.exe'
    Invoke-AndroidBuildStep $jar @('cf','classes.jar','-C','classes','.')
    Invoke-AndroidBuildStep (Join-Path $BuildTools 'd8.bat') @('--lib',$AndroidJar,'--min-api','26','--output','dex','classes.jar',$Zxing)
    Copy-Item -LiteralPath 'base.apk' -Destination 'packed.apk'
    Invoke-AndroidBuildStep $jar @('uf','packed.apk','-C','dex','classes.dex')
    $align = Join-Path $BuildTools 'zipalign.exe'
    Invoke-AndroidBuildStep $align @('-f','4','packed.apk','aligned.apk')
    $apk = 'aligned.apk'
    $suffix = '-unsigned'
    if (!$Unsigned) {
        $apk = 'signed.apk'
        $suffix = ''
        $signer = Join-Path $BuildTools 'apksigner.bat'
        if (!$env:CODEX_MOBILE_STORE_PASS) { $env:CODEX_MOBILE_STORE_PASS = Read-LocalStorePassword }
        $keyVar = if ($env:CODEX_MOBILE_KEY_PASS) { 'CODEX_MOBILE_KEY_PASS' } else { 'CODEX_MOBILE_STORE_PASS' }
        Invoke-AndroidBuildStep $signer @('sign','--ks',$Keystore,'--ks-key-alias',$KeyAlias,'--ks-pass','env:CODEX_MOBILE_STORE_PASS','--key-pass',"env:$keyVar",'--v4-signing-enabled','false','--out',$apk,'aligned.apk')
        Invoke-AndroidBuildStep $signer @('verify','--verbose',$apk)
    }
    Invoke-AndroidBuildStep $align @('-c','4',$apk)
    $details = Invoke-AndroidBuildStep (Join-Path $BuildTools 'aapt.exe') @('dump','badging',$apk)
    $info = $details | Select-Object -First 1
    if (!$info.Contains("name='$package'") -or !$info.Contains("versionName='$release'") -or !$info.Contains("versionCode='$($xml.manifest.versionCode)'")) { throw 'APK manifest mismatch' }
    if ($TestPackage) { $suffix += '-qa' }
    $outDir = if ($TestPackage -or $Unsigned) { $buildRoot } else { $root }
    $target = Join-Path $outDir "CodexRemote-v$release$suffix.apk"
    Copy-Item -LiteralPath $apk -Destination $target -Force
    Write-Output $info
    Write-Output $target
    Write-Output (Get-FileHash -Algorithm SHA256 -LiteralPath $target).Hash
} finally {
    $env:JAVA_HOME = $originalJavaHome
    $env:CODEX_MOBILE_STORE_PASS = $originalPassword
    Pop-Location
    $resolved = (Resolve-Path -LiteralPath $work).Path
    if ((Split-Path -Parent $resolved) -eq (Resolve-Path -LiteralPath $buildRoot).Path -and (Split-Path -Leaf $resolved) -match '^run-[a-f0-9]{32}$') {
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
