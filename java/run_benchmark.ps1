param(
    [string]$DataDir = "../data",
    [int]$NEscenarios = 60000,
    [int]$NAgentes = 5000
)

$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $here

& "$here/build.ps1"
java -cp out tsunami.Benchmark $DataDir $NEscenarios $NAgentes
