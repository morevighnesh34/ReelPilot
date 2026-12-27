param([Parameter(Mandatory=$true)][string]$Sdk, [Parameter(Mandatory=$true)][string]$Jdk)
$ErrorActionPreference='Stop'
$fixtureRoot=$PSScriptRoot
$fixtureOutput=Join-Path $fixtureRoot 'build'
New-Item -ItemType Directory -Force "$fixtureOutput/classes", "$fixtureOutput/dex" | Out-Null
$androidJar=Join-Path $Sdk 'platforms/android-36/android.jar'
$buildTools=Join-Path $Sdk 'build-tools/36.1.0'
& "$Jdk/bin/javac.exe" -source 8 -target 8 -classpath $androidJar -d "$fixtureOutput/classes" "$fixtureRoot/PlaybackFixtureActivity.java"
if ($LASTEXITCODE) { throw 'Fixture Java compilation failed' }
$fixtureClasses=@(Get-ChildItem "$fixtureOutput/classes" -Recurse -Filter *.class | ForEach-Object FullName)
$env:JAVA_HOME=$Jdk
& "$buildTools/d8.bat" --lib $androidJar --min-api 26 --output "$fixtureOutput/dex" $fixtureClasses
if ($LASTEXITCODE) { throw 'Fixture DEX compilation failed' }
& "$buildTools/aapt2.exe" link -I $androidJar --manifest "$fixtureRoot/AndroidManifest.xml" -o "$fixtureOutput/unsigned.apk"
if ($LASTEXITCODE) { throw 'Fixture APK packaging failed' }
Add-Type -AssemblyName System.IO.Compression.FileSystem
$fixtureZip=[System.IO.Compression.ZipFile]::Open("$fixtureOutput/unsigned.apk",'Update')
try { [System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($fixtureZip,"$fixtureOutput/dex/classes.dex",'classes.dex') | Out-Null } finally { $fixtureZip.Dispose() }
& "$buildTools/zipalign.exe" -f 4 "$fixtureOutput/unsigned.apk" "$fixtureOutput/aligned.apk"
if ($LASTEXITCODE) { throw 'Fixture alignment failed' }
if (!(Test-Path "$fixtureOutput/fixture.keystore")) {
    & "$Jdk/bin/keytool.exe" -genkeypair -keystore "$fixtureOutput/fixture.keystore" -storepass android -keypass android -alias fixture -dname 'CN=Validation Fixture' -keyalg RSA -validity 3650
    if ($LASTEXITCODE) { throw 'Fixture signing key creation failed' }
}
& "$buildTools/apksigner.bat" sign --ks "$fixtureOutput/fixture.keystore" --ks-pass pass:android --key-pass pass:android --out "$fixtureOutput/fixture.apk" "$fixtureOutput/aligned.apk"
if ($LASTEXITCODE) { throw 'Fixture signing failed' }
Write-Output "$fixtureOutput/fixture.apk"
