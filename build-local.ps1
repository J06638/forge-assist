# PowerShell 7. JDK 17/21, Android SDK platform 35 and Build Tools 34.0.0.
param([string]$AndroidJar="$env:ANDROID_HOME\platforms\android-35\android.jar",
      [string]$BuildTools="$env:ANDROID_HOME\build-tools\34.0.0",
      [string]$Aapt2="$BuildTools\aapt2.exe",
      [string]$KotlinDir="$PSScriptRoot\.local\kotlin",
      [string]$LocalDir="$PSScriptRoot\.local")
$ErrorActionPreference='Stop'
Set-Location -LiteralPath $PSScriptRoot
$PSNativeCommandUseErrorActionPreference=$true
function Assert-BuildStep { if($LASTEXITCODE -ne 0){throw "Build command failed with exit code $LASTEXITCODE"} }
if(!(Test-Path -LiteralPath $AndroidJar)){throw "Missing Android platform at $AndroidJar"}
if($env:JAVA_HOME){$env:Path="$env:JAVA_HOME\bin;$env:Path"}
$work=Join-Path $LocalDir ("build-"+[Guid]::NewGuid().ToString('N').Substring(0,8))
New-Item -ItemType Directory -Force $KotlinDir,$work,"$work\java","$work\gen","$work\kt","$work\dex" | Out-Null
$libs=foreach($line in Get-Content tools/kotlin-artifacts.txt){
    $hash,$ref=$line.Split(' ')
    $file=Join-Path $KotlinDir $ref.Split('/')[-1]
    if(!(Test-Path -LiteralPath $file)){
        Invoke-WebRequest -Uri "https://repo.maven.apache.org/maven2/$ref" -OutFile $file
    }
    if((Get-FileHash -Algorithm SHA256 -LiteralPath $file).Hash -ne $hash){throw "Unexpected artifact hash for $file"}
    $file
}
$stdlib="$KotlinDir\kotlin-stdlib-1.9.24.jar"
$manifest=Get-Content app/src/main/AndroidManifest.xml -Raw -Encoding utf8
$manifest.Replace('<manifest xmlns:', '<manifest package="com.forge.assist" xmlns:') | Set-Content "$work\AndroidManifest.xml" -Encoding utf8NoBOM
& $Aapt2 compile --dir app/src/main/res -o "$work\res.zip"
Assert-BuildStep
& $Aapt2 link -I $AndroidJar --manifest "$work\AndroidManifest.xml" --min-sdk-version 26 --target-sdk-version 34 --version-code 23 --version-name '2.2.5' --rename-manifest-package com.forge.assist.forgekit --java "$work\gen" -o "$work\res.apk" "$work\res.zip"
Assert-BuildStep
$javaFiles=(Get-ChildItem app/src/main/java,"$work\gen" -Recurse -Filter *.java).FullName
& javac -encoding UTF-8 --release 17 -cp "$AndroidJar;$stdlib" -d "$work\java" @javaFiles
Assert-BuildStep
$ktFiles=(Get-ChildItem app/src/main/java -Recurse -Filter *.kt).FullName
& java '-Dfile.encoding=UTF-8' -cp ($libs -join ';') org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 -classpath "$AndroidJar;$stdlib;$work\java" -d "$work\kt" @ktFiles
Assert-BuildStep
& jar --create --file "$work\classes.jar" -C "$work\java" . -C "$work\kt" .
Assert-BuildStep
& java -cp "$BuildTools\lib\d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib $AndroidJar --output "$work\dex" "$work\classes.jar" $stdlib
Assert-BuildStep
$zip=[IO.Compression.ZipFile]::Open("$work\res.apk",'Update')
try{
    foreach($d in Get-ChildItem "$work\dex" -Filter '*.dex'){
        [IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip,$d.FullName,$d.Name,[IO.Compression.CompressionLevel]::Optimal) | Out-Null
    }
}finally{$zip.Dispose()}
& "$BuildTools\zipalign.exe" -f 4 "$work\res.apk" "$work\aligned.apk"
Assert-BuildStep
# The locally generated signing identity remains in the private build directory.
$key="$LocalDir\forge-local.p12"
if(!(Test-Path -LiteralPath $key)){
    [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32)) |Set-Content "$LocalDir\pass.txt" -Encoding ascii
    & keytool -genkeypair -keystore $key -storetype PKCS12 -storepass:file "$LocalDir\pass.txt" -alias forge-local -keyalg RSA -keysize 3072 -validity 9500 -dname 'CN=Forge Assist Local Build'
    Assert-BuildStep
}
& java -jar "$BuildTools\lib\apksigner.jar" sign --ks $key --ks-pass "file:$LocalDir\pass.txt" --v4-signing-enabled false --out "$LocalDir\forge-assist-2.2.5.apk" "$work\aligned.apk"
Assert-BuildStep
& java -jar "$BuildTools\lib\apksigner.jar" verify --verbose --print-certs "$LocalDir\forge-assist-2.2.5.apk"
Assert-BuildStep
& "$BuildTools\zipalign.exe" -c 4 "$LocalDir\forge-assist-2.2.5.apk"
Assert-BuildStep
Get-FileHash "$LocalDir\forge-assist-2.2.5.apk"
