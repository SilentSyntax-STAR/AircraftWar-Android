param([int]$Port = 8080)
$ErrorActionPreference = 'Stop'
$serverNode = (Get-Command node -ErrorAction SilentlyContinue).Source
if (-not $serverNode) {
    $serverNode = Get-ChildItem -Path 'C:/Program Files/WindowsApps/OpenAI.CodexPrimaryRuntime.*/dependencies/node/bin/node.exe' -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending | Select-Object -First 1 -ExpandProperty FullName
}
if (-not $serverNode) { throw 'Node.js 22 or newer is required.' }
if (-not (Test-Path -LiteralPath "$PSScriptRoot/node_modules/ws")) { throw 'Run npm install in the server directory first.' }
$env:PORT = "$Port"
& $serverNode "$PSScriptRoot/server.mjs"
