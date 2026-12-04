param(
    [string]$OutDir = "out"
)

$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $here

if (-not (Test-Path $OutDir)) {
    New-Item -ItemType Directory -Path $OutDir | Out-Null
}

$sources = Get-ChildItem -Path "src/tsunami" -Filter "*.java" | ForEach-Object { $_.FullName }
Write-Host "Compilando $($sources.Count) archivos .java -> $OutDir"
javac -d $OutDir $sources
Write-Host "Listo."
