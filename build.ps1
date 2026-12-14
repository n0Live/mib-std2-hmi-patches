param(
    [string]$Firmware,
    [ValidateSet('all', 'parameters', 'wheel-heat', 'speed-warning', 'qi-charge', 'awd')]
    [string]$Project,
    [string]$JdkHome,
    [string]$Python = 'python'
)
$ErrorActionPreference = 'Stop'

function Find-DockerCli {
    $command = Get-Command docker.exe -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($command) { return $command.Source }
    foreach ($root in $dockerRoots) {
        $candidate = Join-Path $root 'resources\bin\docker.exe'
        if (Test-Path -LiteralPath $candidate -PathType Leaf) { return $candidate }
    }
}

function Get-DockerOsType([string]$cli) {
    $ErrorActionPreference = 'Continue'
    $PSNativeCommandUseErrorActionPreference = $false
    $os = & $cli info --format '{{.OSType}}' 2>$null
    if ($LASTEXITCODE -eq 0) { return "$os".Trim() }
}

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
    $dockerRoots = @(
        (Join-Path $env:LOCALAPPDATA 'Programs\DockerDesktop')
        (Join-Path $env:ProgramFiles 'Docker\Docker')
    )
    $dockerDownload = 'https://docs.docker.com/desktop/setup/install/windows-install/'
    $docker = Find-DockerCli
    if (-not $docker) {
        Write-Host 'Docker Desktop is required for this build.'
        $winget = Get-Command winget.exe -CommandType Application -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if (-not $winget) {
            Write-Host "Download Docker Desktop: $dockerDownload"
            if ((Read-Host 'Open the download page? [y/N]') -match '^(y|yes)$') {
                Start-Process -FilePath $dockerDownload
            }
            exit 1
        }

        Write-Host 'WinGet will accept the package and source agreements. Setup may require elevation or a restart.'
        if ((Read-Host 'Install Docker Desktop with WinGet? [y/N]') -notmatch '^(y|yes)$') {
            Write-Host "Download Docker Desktop: $dockerDownload"
            exit 1
        }
        & $winget.Source install --id Docker.DockerDesktop --exact --accept-package-agreements --accept-source-agreements
        $installExit = $LASTEXITCODE
        $docker = Find-DockerCli
        if (-not $docker) {
            throw "Docker Desktop CLI was not found after installation (WinGet exit $installExit). Finish setup or restart Windows if prompted. $dockerDownload"
        }
    }

    $dockerOs = Get-DockerOsType $docker
    if (-not $dockerOs) {
        if (-not (Get-Process -Name 'Docker Desktop' -ErrorAction SilentlyContinue)) {
            $desktop = $dockerRoots | ForEach-Object { Join-Path $_ 'Docker Desktop.exe' } |
                Where-Object { Test-Path -LiteralPath $_ -PathType Leaf } | Select-Object -First 1
            if (-not $desktop) {
                throw 'Docker Desktop was not found. Start your Docker engine and run the build again.'
            }
            Write-Host 'Starting Docker Desktop...'
            Start-Process -FilePath $desktop -WindowStyle Hidden
        }
        Write-Host 'Waiting for the Docker engine. Complete Docker Desktop setup if prompted.'
        $deadline = (Get-Date).AddMinutes(5)
        while (-not $dockerOs -and (Get-Date) -lt $deadline) {
            Start-Sleep -Seconds 3
            $dockerOs = Get-DockerOsType $docker
        }
        if (-not $dockerOs) {
            throw 'The Docker engine did not become ready within five minutes. Check Docker Desktop and restart Windows if setup asks for it.'
        }
    }
    if ($dockerOs -ne 'linux') { throw 'Switch Docker Desktop to Linux containers.' }
    Write-Host 'Preparing Docker build image...'
    & $docker build -t mib-std2-hmi-patches-build -f (Join-Path $PSScriptRoot 'docker\Dockerfile') $PSScriptRoot
    if ($LASTEXITCODE -ne 0) { throw 'Docker image build failed' }
    $mounts = @('-v', "${PSScriptRoot}:/work")
    if ($Firmware) {
        $containerFile = "/input/MIBHMI$extension"
        $mounts += @('-v', "${firmwarePath}:${containerFile}:ro")
        $inputArgs = @($containerFile)
    }
    & $docker run --rm -i @mounts mib-std2-hmi-patches-build @inputArgs @selection
    if ($LASTEXITCODE -ne 0) { throw "Build failed (exit $LASTEXITCODE)" }
}
