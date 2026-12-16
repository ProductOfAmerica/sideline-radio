<#
.SYNOPSIS
    Tags a new Sideline Radio release in Git, runs unit tests, pushes the branch and tag so GitHub Actions
    builds, signs and publishes the APK, and optionally installs the release build onto a connected phone.

.EXAMPLE
    .\release.ps1               # Auto-bumps patch (e.g. v0.2.3 -> v0.2.4)
    .\release.ps1 minor         # Bumps minor (e.g. v0.2.3 -> v0.3.0)
    .\release.ps1 major         # Bumps major (e.g. v0.2.3 -> v1.0.0)
    .\release.ps1 0.3.2         # Explicit version
    .\release.ps1 -NoInstall    # Skips installing release build onto connected phone
    .\release.ps1 -DryRun       # Shows what version/tag would be released without tagging, building or pushing
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [string]$Target = "patch",

    [switch]$NoInstall,

    [switch]$DryRun
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

Push-Location $PSScriptRoot
try {
    # 1. Preflight: require a clean working tree (unless previewing with -DryRun).
    $dirty = @(git status --porcelain)
    if ($dirty.Count -gt 0 -and -not $DryRun) {
        throw "Working tree has uncommitted changes. Commit or stash them before releasing:`n$($dirty -join "`n")"
    }

    # 2. Preflight: ensure HEAD is not already tagged with a release tag.
    $headTags = @(git tag --points-at HEAD "v[0-9]*")
    if ($headTags.Count -gt 0 -and -not $DryRun) {
        throw "HEAD is already tagged ($($headTags -join ', ')). Commit new changes before creating another release."
    }

    # 3. Find the highest existing vX.Y.Z tag.
    $parsedTags = foreach ($rawTag in @(git tag -l "v[0-9]*")) {
        if ($rawTag -match '^v(\d+)\.(\d+)\.(\d+)$') {
            [PSCustomObject]@{
                Tag   = $rawTag
                Major = [int]$Matches[1]
                Minor = [int]$Matches[2]
                Patch = [int]$Matches[3]
                Code  = ([int]$Matches[1] * 1000000) + ([int]$Matches[2] * 1000) + [int]$Matches[3]
            }
        }
    }

    $latest = $parsedTags | Sort-Object Major, Minor, Patch -Descending | Select-Object -First 1
    $curMajor = if ($null -ne $latest) { $latest.Major } else { 0 }
    $curMinor = if ($null -ne $latest) { $latest.Minor } else { 0 }
    $curPatch = if ($null -ne $latest) { $latest.Patch } else { 0 }
    $curCode  = if ($null -ne $latest) { $latest.Code }  else { 0 }

    # 4. Resolve next version from $Target.
    switch -Regex ($Target) {
        '^patch$' {
            $nextMajor = $curMajor
            $nextMinor = $curMinor
            $nextPatch = $curPatch + 1
        }
        '^minor$' {
            $nextMajor = $curMajor
            $nextMinor = $curMinor + 1
            $nextPatch = 0
        }
        '^major$' {
            $nextMajor = $curMajor + 1
            $nextMinor = 0
            $nextPatch = 0
        }
        '^v?(\d+)\.(\d+)\.(\d+)$' {
            $nextMajor = [int]$Matches[1]
            $nextMinor = [int]$Matches[2]
            $nextPatch = [int]$Matches[3]
        }
        default {
            throw "Invalid target '$Target'. Usage: .\release.ps1 [patch|minor|major|X.Y.Z] [-NoInstall] [-DryRun]"
        }
    }

    if ($nextMinor -gt 999 -or $nextPatch -gt 999) {
        throw "Minor ($nextMinor) and patch ($nextPatch) must each be <= 999."
    }

    $versionName = "$nextMajor.$nextMinor.$nextPatch"
    $versionCode = ($nextMajor * 1000000) + ($nextMinor * 1000) + $nextPatch
    $newTag      = "v$versionName"

    if ($versionCode -le $curCode) {
        $prevLabel = if ($null -ne $latest) { $latest.Tag } else { "(none)" }
        throw "Target version $newTag (versionCode $versionCode) must be newer than latest tag $prevLabel (versionCode $curCode)."
    }

    $existingTag = @(git tag -l $newTag)
    if ($existingTag.Count -gt 0) {
        throw "Git tag $newTag already exists."
    }

    # The branch is pushed before the tag so the pre-push hook checks the release's commits. A detached HEAD pushes only the tag.
    $branch   = git symbolic-ref --short -q HEAD
    $pushRefs = @(@($branch, $newTag) | Where-Object { $_ })

    $prevDisplay = if ($null -ne $latest) { $latest.Tag } else { "(none)" }
    Write-Host "Release plan: $prevDisplay -> $newTag (versionCode $versionCode)" -ForegroundColor Cyan

    if ($DryRun) {
        $headSha = git rev-parse --short HEAD
        Write-Host "[DryRun] Would create annotated tag $newTag on $headSha"
        Write-Host "[DryRun] Would push $($pushRefs -join ' and ') to origin, where GitHub Actions builds and publishes the signed APK"
        return
    }

    # 5. Tag HEAD, run tests + release build, then push. Any failure deletes the tag again.
    git tag -a $newTag -m "Release $versionName"
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to create Git tag $newTag."
    }

    try {
        Write-Host "Running unit tests and building the release build..." -ForegroundColor Cyan
        & .\gradlew.bat :app:testDebugUnitTest :platform-android:testDebugUnitTest :ui:testDebugUnitTest :core:test :app:assembleRelease
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle build failed with exit code $LASTEXITCODE."
        }

        # One push per ref: pushed in the same push as the branch, the tag started no workflow run (2026-12-15).
        foreach ($ref in $pushRefs) {
            Write-Host "Pushing $ref to origin..." -ForegroundColor Cyan
            git push origin $ref
            if ($LASTEXITCODE -ne 0) {
                throw "git push of $ref failed with exit code $LASTEXITCODE."
            }
        }
    } catch {
        Write-Warning "Release stopped; deleting tag $newTag."
        git tag -d $newTag | Out-Null
        throw
    }

    # 6. Resolve the Android SDK for the optional device install.
    $sdkDir = $null
    $localProps = Join-Path $PSScriptRoot "local.properties"
    if (Test-Path $localProps) {
        foreach ($line in Get-Content $localProps) {
            if ($line -match '^\s*sdk\.dir\s*=\s*(.+)$') {
                $sdkDir = ($Matches[1].Trim() -replace '\\:', ':' -replace '\\\\', '\')
                break
            }
        }
    }
    if (-not $sdkDir -or -not (Test-Path $sdkDir)) {
        $sdkDir = Join-Path $env:LOCALAPPDATA "Android\Sdk"
    }

    # 7. Install compiled release build on connected phone if present.
    $phoneInstalled = $false
    if (-not $NoInstall -and (Test-Path $sdkDir)) {
        $adb = Join-Path $sdkDir "platform-tools\adb.exe"
        if (Test-Path $adb) {
            $connected = @(& $adb devices | Where-Object { $_ -match '^\S+\s+device$' })
            if ($connected.Count -gt 0) {
                Write-Host "Connected device detected -- installing release build..." -ForegroundColor Cyan
                & .\gradlew.bat :app:installRelease
                if ($LASTEXITCODE -eq 0) {
                    $phoneInstalled = $true
                } else {
                    Write-Warning "installRelease exited with code $LASTEXITCODE (the tag is pushed, so GitHub Actions still publishes the release)."
                }
            }
        }
    }

    # 8. Print release summary.
    $phoneSummary = if ($phoneInstalled) {
        "Installed (:app:installRelease)"
    } elseif ($NoInstall) {
        "Skipped (-NoInstall)"
    } else {
        "No connected device"
    }

    $repoUrl = "https://github.com/" + ((git remote get-url origin) -replace '^.*github\.com[:/]', '' -replace '\.git$', '')

    Write-Host ""
    Write-Host "Release $newTag pushed!" -ForegroundColor Green
    Write-Host "  Version:      $versionName (versionCode $versionCode)"
    Write-Host "  Signed APK:   GitHub Actions builds and publishes it: $repoUrl/actions/workflows/release.yml"
    Write-Host "  Release page: $repoUrl/releases/tag/$newTag"
    Write-Host "  Phone sync:   $phoneSummary"
} finally {
    Pop-Location
}
