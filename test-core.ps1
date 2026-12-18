$ErrorActionPreference = 'Stop'
$testJdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'D:/AndroidStudio/jbr' }
$testOutput = Join-Path $PSScriptRoot 'tests/build'
New-Item -ItemType Directory -Force -Path $testOutput | Out-Null
$modelRoot = Join-Path $PSScriptRoot 'app/src/main/java/edu/hitsz'
$testSources = @()
foreach ($pkg in @('aircraft','bullet','strategy','observer','prop','basic')) {
    $testSources += (Get-ChildItem -LiteralPath "$modelRoot/$pkg" -Filter '*.java').FullName
}
foreach ($name in @('Main','Difficulty','ImageManager','SoundPlayer','Game','GameMode','Loadout','BattleStats','Career','BattleEffect','DailyTask','CampaignRating')) { $testSources += "$modelRoot/application/$name.java" }
$testSources += "$PSScriptRoot/tests/CoreGameTest.java"
& "$testJdk/bin/javac.exe" -encoding UTF-8 -d $testOutput @testSources
if ($LASTEXITCODE -ne 0) { throw 'Core compilation failed.' }
& "$testJdk/bin/java.exe" -cp $testOutput CoreGameTest
if ($LASTEXITCODE -ne 0) { throw 'Core checks failed.' }
