# WakeMe v2 Launcher (Java 17 GeoWakeEngine + Python FastAPI + MongoDB + Three.js UI)
$ErrorActionPreference = "Stop"
$Root = Split-Path -Parent $MyInvocation.MyCommand.Path

Write-Host "1) Compiling Java 17 GeoWakeEngine..." -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path "$Root\java-service\out" | Out-Null
javac -d "$Root\java-service\out" "$Root\java-service\GeoWakeEngine.java"

Write-Host "2) Starting Java 17 GeoWakeEngine on http://127.0.0.1:8085 ..." -ForegroundColor Cyan
$JavaProc = Start-Process -FilePath "java" -ArgumentList "-cp `"$Root\java-service\out`" GeoWakeEngine" -PassThru -NoNewWindow

Write-Host "3) Starting Python FastAPI backend + Three.js UI on http://localhost:8000 ..." -ForegroundColor Cyan
try {
    Set-Location "$Root\backend"
    python main.py
} finally {
    if ($JavaProc -and -not $JavaProc.HasExited) {
        Stop-Process -Id $JavaProc.Id -Force -ErrorAction SilentlyContinue
    }
}
