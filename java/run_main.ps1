param(
    [string]$DataDir = "../data"
)

$ErrorActionPreference = "Stop"
$here = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $here

& "$here/build.ps1"
java -cp out tsunami.Main $DataDir
