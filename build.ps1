param(
    [string]$Firmware,
    [ValidateSet('all', 'parameters', 'wheel-heat', 'speed-warning', 'qi-charge')]
    [string]$Project,
    [string]$JdkHome,
    [string]$Python = 'python'
)
$ErrorActionPreference = 'Stop'
$inputArgs = @()
if ($Firmware) {
    $firmwarePath = (Resolve-Path -LiteralPath $Firmware).Path
    $extension = [IO.Path]::GetExtension($firmwarePath).ToLowerInvariant()
    if ($extension -notin '.jar', '.jxe' -or !(Test-Path -LiteralPath $firmwarePath -PathType Leaf)) {
        throw 'Expected an existing MIBHMI.jar or MIBHMI.jxe'
    }
    $inputArgs = @($firmwarePath)
}
$selection = @()
if ($Project) { $selection = @('--project', $Project) }
if ($JdkHome) {
    $previousJavaHome = $env:JAVA_HOME
    try {
        $env:JAVA_HOME = (Resolve-Path -LiteralPath $JdkHome).Path
        & $Python -B (Join-Path $PSScriptRoot 'build.py') @inputArgs @selection
        if ($LASTEXITCODE -ne 0) { throw "Build failed (exit $LASTEXITCODE)" }
    } finally {
        $env:JAVA_HOME = $previousJavaHome
    }
} else {
    Write-Host 'Preparing Docker build image...'
    & docker build -t mib-std2-hmi-patches-build -f (Join-Path $PSScriptRoot 'docker\Dockerfile') $PSScriptRoot
    if ($LASTEXITCODE -ne 0) { throw 'Docker image build failed' }
    $mounts = @('-v', "${PSScriptRoot}:/work")
    if ($Firmware) {
        $containerFile = "/input/MIBHMI$extension"
        $mounts += @('-v', "${firmwarePath}:${containerFile}:ro")
        $inputArgs = @($containerFile)
    }
    & docker run --rm -i @mounts mib-std2-hmi-patches-build @inputArgs @selection
    if ($LASTEXITCODE -ne 0) { throw "Build failed (exit $LASTEXITCODE)" }
}
