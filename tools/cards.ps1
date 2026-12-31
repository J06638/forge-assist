# PowerShell 7.4+; run tools/replay.ps1 on the first recording before this test.
param([Parameter(Mandatory=$true)][string]$OrangeVideo,
      [Parameter(Mandatory=$true)][string]$YellowVideo,
      [string]$Python='python')
$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$true
$orange=(Resolve-Path -LiteralPath $OrangeVideo).Path
$yellow=(Resolve-Path -LiteralPath $YellowVideo).Path
if((Get-FileHash -Algorithm SHA256 -LiteralPath $orange).Hash -ne '5C419BA763F7BC3F416E41D165EB4E504532D13E5D83BB68BDE6F8DA1E2AC2E6' -or
   (Get-FileHash -Algorithm SHA256 -LiteralPath $yellow).Hash -ne '78066A9C0F4F64AC188B32B157F7506AA89F3FAB28CAE69B6199740CBE48F5FB'){
    throw 'Expected original orange-only and yellow-only card recordings.'
}
Push-Location (Split-Path -Parent $PSScriptRoot)
try{
    foreach ($f in 'work/scan.rgb','work/pts.txt'){
        if(!(Test-Path -LiteralPath $f)){throw 'Prepare first recording using tools/replay.ps1 first.'}
    }
    & $Python -B tools/prepare_orange.py $orange
    & $Python -B tools/prepare_orange.py $yellow --yellow
    $src='app/src/main/java/com/forge/assist'
    & javac --release 17 -encoding UTF-8 -d work "$src/Tracker.java" "$src/Motion.java" tools/PreviousTracker.java tools/MonoReplay.java tools/CardCases.java
    Push-Location work
    try{
        & java -cp . com.forge.assist.MonoReplay orange
        & java -cp . com.forge.assist.MonoReplay yellow
        & java -cp . com.forge.assist.CardCases
        & $Python -B ../tools/single_report.py
        & $Python -B ../tools/mono_report.py
    }finally{Pop-Location}
}finally{Pop-Location}
