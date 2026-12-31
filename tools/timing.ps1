# Run tools/replay.ps1 with the first clip to generate work/scan.rgb and reference.csv.
param([Parameter(Mandatory=$true)][string]$FirstVideo,
      [Parameter(Mandatory=$true)][string]$SecondVideo,
      [string]$Python='python',[string]$FFmpeg='ffmpeg')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$first=(Resolve-Path -LiteralPath $FirstVideo).Path
$second=(Resolve-Path -LiteralPath $SecondVideo).Path
if((Get-FileHash -Algorithm SHA256 -LiteralPath $first).Hash -ne '1BDC5A1E8EB1CD49119BA1499FBA961387CFB3B3B0E07F5902C6C5F41DBC7FD6' -or
   (Get-FileHash -Algorithm SHA256 -LiteralPath $second).Hash -ne '64BD2F206A73CCB9594D68E085950F99AC64C4D091CD6D8C20B7CCE58904BE71'){
    throw 'Supply the original unedited 9407-frame and 1904-frame recordings in this order.'
}
Push-Location (Split-Path -Parent $PSScriptRoot)
try{
    foreach ($f in 'work/scan.rgb','work/pts.txt','work/reference.csv'){
        if(!(Test-Path -LiteralPath $f)){throw 'Run tools/replay.ps1 first.'}
    }
    if(!(Test-Path -LiteralPath work/v222_full.rgb)){
        & $FFmpeg -nostdin -v error -noautorotate -i $first -map 0:v:0 -vf "crop=750:3168:42:0,scale=375:1584:flags=area,transpose=2,format=rgb24,setpts=N/(60*TB)" -r 60 -vsync 0 -f rawvideo work/v222_full.rgb
    }
    if((Get-Item work/v222_full.rgb).Length -ne 16763274000){throw 'Incomplete first recording crop'}
    & $Python -B tools/prepare_live.py $second
    $src='app/src/main/java/com/forge/assist'
    & javac --release 17 -encoding UTF-8 -d work "$src/Tracker.java" "$src/Motion.java" tools/OldTracker.java tools/TimingReplay.java tools/StressReplay.java tools/ScreenReplay.java tools/ChainReplay.java
    Push-Location work
    try{
        & java -cp . com.forge.assist.TimingReplay real
        & java -cp . com.forge.assist.TimingReplay orig
        & java -cp . com.forge.assist.StressReplay
        foreach($mode in 'hidden','small','large','bgra','nohammer','black'){
            & java -cp . com.forge.assist.ScreenReplay $mode 360 660
        }
        & $Python -B ../tools/check_timing.py
        & $Python -B ../tools/export_live.py
        & java -cp . com.forge.assist.ChainReplay real
        & java -cp . com.forge.assist.ChainReplay orig
        & $Python -B ../tools/chain_report.py
        & java -cp . com.forge.assist.ChainReplay real cards
        & java -cp . com.forge.assist.ChainReplay orig cards
        & $Python -B ../tools/card_report.py
        foreach($m in 'hidden','small','large','bgra','nohammer','black'){
            & java -cp . com.forge.assist.ScreenReplay $m 360 660 right
        }
    }finally{Pop-Location}
}finally{Pop-Location}
