param(
    [string]$Firmware,
    [ValidateSet('all', 'parameters', 'wheel-heat', 'speed-warning', 'qi-charge', 'awd')]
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
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        $dockerBin = Join-Path $env:ProgramFiles 'Docker\Docker\resources\bin'
        if (-not (Test-Path -LiteralPath (Join-Path $dockerBin 'docker.exe') -PathType Leaf)) {
            throw 'Docker is required. Install Docker Desktop, then try again.'
        }
        $env:Path += ";$dockerBin"
    }
    $dockerOs = & {
        $ErrorActionPreference = 'Continue'
        $PSNativeCommandUseErrorActionPreference = $false
        $os = & docker info --format '{{.OSType}}' 2>$null
        if ($LASTEXITCODE -eq 0) { $os }
    }
    if (-not $dockerOs) {
        throw 'The Docker engine is unavailable. Start Docker Desktop, then try again.'
    }
    if ($dockerOs -ne 'linux') { throw 'Switch Docker Desktop to Linux containers.' }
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
