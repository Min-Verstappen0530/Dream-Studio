param(
    [Parameter(Mandatory = $true)] [string] $InstancePath,
    [string] $JdkPath,
    [string] $FabricApiPath,
    [string] $FabricLoaderPath,
    [string] $ReiPath,
    [string] $JeiPath,
    [string] $ArchitecturyPath,
    [string] $BasicMathPath,
    [string] $BuildPath = (Join-Path $PSScriptRoot 'build/local')
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

if (!$JdkPath) {
    $properties = & java.exe '-XshowSettings:properties' '-version' 2>&1
    $javaHome = $properties | Select-String '^\s*java\.home\s*=\s*(.+)$' | Select-Object -First 1
    if (!$javaHome) { throw 'Specify the JDK 25 directory with -JdkPath.' }
    $JdkPath = $javaHome.Matches[0].Groups[1].Value.Trim()
}

function Invoke-Jdk([string] $Tool, [string[]] $Arguments) {
    $command = Join-Path $JdkPath "bin/$Tool.exe"
    if (!(Test-Path -LiteralPath $command -PathType Leaf)) {
        throw "Missing $command. Specify the JDK 25 directory with -JdkPath."
    }
    & $command @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Tool failed with exit code $LASTEXITCODE." }
}

$instance = Get-Item -LiteralPath $InstancePath
$instanceName = $instance.Name
$profile = Get-Content -LiteralPath (Join-Path $instance.FullName "$instanceName.json") -Raw |
    ConvertFrom-Json
$libraries = Join-Path $instance.Parent.Parent.FullName 'libraries'
$minecraft = Join-Path $instance.FullName "$instanceName.jar"
$fabricApi = if ($FabricApiPath) { (Resolve-Path -LiteralPath $FabricApiPath).Path } else { Join-Path $instance.FullName 'mods/fabric-api-0.166.2+26.3.jar' }
$fabricLoader = if ($FabricLoaderPath) { (Resolve-Path -LiteralPath $FabricLoaderPath).Path } else { Join-Path $libraries 'net/fabricmc/fabric-loader/0.20.0/fabric-loader-0.20.0.jar' }
foreach ($dependency in @($minecraft, $fabricApi, $fabricLoader)) {
    if (!(Test-Path -LiteralPath $dependency -PathType Leaf)) { throw "Missing $dependency" }
}

$output = (New-Item -Path $BuildPath -ItemType Directory -Force).FullName
$stage = Join-Path $output ([guid]::NewGuid().ToString('N'))
$api = (New-Item -Path (Join-Path $stage 'api') -ItemType Directory -Force).FullName
$classes = (New-Item -Path (Join-Path $stage 'classes') -ItemType Directory -Force).FullName
$tests = (New-Item -Path (Join-Path $stage 'tests') -ItemType Directory -Force).FullName

Push-Location $api
try {
    Invoke-Jdk 'jar' @('xf', $fabricApi, 'META-INF/jars')
    Invoke-Jdk 'jar' @('xf', $fabricLoader, 'META-INF/jars')
}
finally { Pop-Location }

if (!$ReiPath) { $ReiPath = (Get-ChildItem -LiteralPath (Join-Path $instance.FullName 'mods') -Filter '*RoughlyEnoughItems*.jar' | Select-Object -First 1).FullName }
if (!$ArchitecturyPath) { $ArchitecturyPath = (Get-ChildItem -LiteralPath (Join-Path $instance.FullName 'mods') -Filter 'architectury*.jar' | Select-Object -First 1).FullName }
if (!$JeiPath) { $JeiPath = Get-ChildItem -LiteralPath (Join-Path $instance.FullName 'mods') -Filter 'jei-*.jar' | Select-Object -First 1 -ExpandProperty FullName }
if (!$BasicMathPath) {
    $cloth = Get-ChildItem -LiteralPath (Join-Path $instance.FullName 'mods') -Filter '*cloth-config*.jar' | Select-Object -First 1
    if ($cloth) {
        Push-Location $api
        try { Invoke-Jdk 'jar' @('xf', $cloth.FullName, 'META-INF/jars') }
        finally { Pop-Location }
    }
}
$classpath = @($minecraft, $fabricLoader, $ReiPath, $ArchitecturyPath, $JeiPath, $BasicMathPath)
$classpath += Get-ChildItem -LiteralPath (Join-Path $api 'META-INF/jars') -Filter '*.jar' |
    ForEach-Object FullName
foreach ($library in $profile.libraries) {
    $parts = $library.name.Split(':')
    if ($parts.Length -lt 3) { continue }
    $group = $parts[0].Replace('.', '/')
    $artifact = $parts[1]
    $version = $parts[2]
    $path = Join-Path $libraries "$group/$artifact/$version/$artifact-$version.jar"
    if (Test-Path -LiteralPath $path -PathType Leaf) { $classpath += $path }
}

$source = Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src/main/java') -Recurse -Filter '*.java'
$arguments = @('--release', '25', '-encoding', 'UTF-8', '-cp', ($classpath -join ';'), '-d', $classes)
$arguments += $source | ForEach-Object FullName
$argFile = Join-Path $stage 'javac.args'
$quoted = $arguments | ForEach-Object { '"' + $_.Replace('\', '/') + '"' }
[IO.File]::WriteAllLines($argFile, [string[]] $quoted, [Text.UTF8Encoding]::new($false))
Invoke-Jdk 'javac' @("@$argFile")

$test = Join-Path $PSScriptRoot 'src/test/java/dev/physicalcamera/CameraCheck.java'
Invoke-Jdk 'javac' @('--release', '25', '-cp', $classes, '-d', $tests, $test)
$resources = Join-Path $PSScriptRoot 'src/main/resources'
Invoke-Jdk 'java' @('-cp', "$classes;$tests;$resources", 'dev.physicalcamera.CameraCheck', (Join-Path $output 'camera-check'))

$mod = Get-Content -LiteralPath (Join-Path $resources 'fabric.mod.json') -Raw | ConvertFrom-Json
$jar = Join-Path $output "dream-studio-$($mod.version).jar"
Invoke-Jdk 'jar' @('--create', '--file', $jar, '-C', $classes, '.', '-C', $resources, '.')
Write-Output $jar


