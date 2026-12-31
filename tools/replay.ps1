# PowerShell 7. Run from a clean project folder, supply the original untrimmed MP4.
param([Parameter(Mandatory=$true)][string]$Video,[string]$Python="python")
$ErrorActionPreference="Stop"
$PSNativeCommandUseErrorActionPreference=$true
$videoPath=(Resolve-Path -LiteralPath $Video).Path
$repo=Split-Path -Parent $PSScriptRoot
if((Get-FileHash -Algorithm SHA256 -LiteralPath $videoPath).Hash -ne "1BDC5A1E8EB1CD49119BA1499FBA961387CFB3B3B0E07F5902C6C5F41DBC7FD6"){
    throw "This test is for the original unmodified recording only."
}
Push-Location $repo
try{
    & $Python -B tools/prepare_recording.py $videoPath
    if($LASTEXITCODE -ne 0){throw "Decode failed"}
    & javac -encoding UTF-8 -d work app/src/main/java/com/forge/assist/Tracker.java app/src/main/java/com/forge/assist/Motion.java tools/Replay.java
    if($LASTEXITCODE -ne 0){throw "Compilation failed"}
    Push-Location work
    try{
        foreach($lead in 33,50,67){
            & java -cp . com.forge.assist.Replay $lead 1
            if($LASTEXITCODE -ne 0){throw "Replay failed"}
        }
        & java -cp . com.forge.assist.Replay 50 2
        if($LASTEXITCODE -ne 0){throw "Replay failed"}
    }finally{Pop-Location}
    & $Python -B tools/reference.py
    if($LASTEXITCODE -ne 0){throw "Reference failed"}
    & $Python -B tools/report.py
    if($LASTEXITCODE -ne 0){throw "Report failed"}
}finally{Pop-Location}
