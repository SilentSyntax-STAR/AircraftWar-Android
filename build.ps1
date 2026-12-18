param([switch]$SkipLint)
$ErrorActionPreference = 'Stop'
if (-not $env:JAVA_HOME -and (Test-Path -LiteralPath 'D:/AndroidStudio/jbr/bin/java.exe')) { $env:JAVA_HOME = 'D:/AndroidStudio/jbr' }
if (-not $env:JAVA_HOME) { throw 'Please set JAVA_HOME to Android Studio jbr.' }
$buildTasks = @('assembleDebug')
if (-not $SkipLint) { $buildTasks += 'lintDebug' }
& "$PSScriptRoot/gradlew.bat" -p $PSScriptRoot @buildTasks --no-daemon --console plain
if ($LASTEXITCODE -ne 0) { throw 'Android build failed. Read the error above.' }
Write-Host "APK: $PSScriptRoot/app/build/outputs/apk/debug/app-debug.apk"
