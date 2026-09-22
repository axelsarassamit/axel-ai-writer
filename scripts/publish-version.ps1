[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidatePattern('^\d+\.\d+\.\d+$')]
    [string]$Version
)

$ErrorActionPreference = 'Stop'
$repositoryRoot = Split-Path -Parent $PSScriptRoot
$buildFile = Join-Path $repositoryRoot 'android/app/build.gradle.kts'

Push-Location $repositoryRoot
try {
    $branch = git branch --show-current
    if ($branch -ne 'main') {
        throw "Releases must be published from main. Current branch: $branch"
    }

    if (git status --porcelain) {
        throw 'The working tree must be clean before publishing a version.'
    }

    $buildText = Get-Content -LiteralPath $buildFile -Raw
    $versionCodeMatch = [regex]::Match($buildText, 'versionCode\s*=\s*(\d+)')
    $versionNameMatch = [regex]::Match($buildText, 'versionName\s*=\s*"([^"]+)"')
    if (-not $versionCodeMatch.Success -or -not $versionNameMatch.Success) {
        throw 'Could not locate versionCode and versionName in the Android build file.'
    }

    if ($versionNameMatch.Groups[1].Value -eq $Version) {
        throw "Version $Version is already declared. Choose a new version."
    }

    $nextVersionCode = [int]$versionCodeMatch.Groups[1].Value + 1
    $updatedText = [regex]::Replace($buildText, 'versionCode\s*=\s*\d+', "versionCode = $nextVersionCode", 1)
    $updatedText = [regex]::Replace($updatedText, 'versionName\s*=\s*"[^"]+"', "versionName = `"$Version`"", 1)
    Set-Content -LiteralPath $buildFile -Value $updatedText -NoNewline

    git diff --check
    git add -- $buildFile
    git diff --cached --check
    git commit -m "Release v$Version"
    git push origin main

    Write-Host "Published source for v$Version. GitHub Actions will build and release the APK."
}
finally {
    Pop-Location
}
