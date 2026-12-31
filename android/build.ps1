param([switch]$CreateSigningKey)
$ErrorActionPreference = 'Stop'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA/Android/Sdk" }
$jdk = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { 'C:/Program Files/Java/jdk-21' }
$tools = "$sdk/build-tools/35.0.0"
$platform = "$sdk/platforms/android-35/android.jar"
$keys = "$env:USERPROFILE/.android/merasamaj-list"
$store = "$keys/release.p12"
$out = Join-Path (Split-Path $PSScriptRoot) 'output/android'
$work = Join-Path $out ([guid]::NewGuid().ToString())
$version = ([xml](Get-Content "$PSScriptRoot/AndroidManifest.xml" -Raw)).manifest.versionName
$apk = "$out/MeraSamaj-list-$version.apk"
function Invoke-BuildTool($tool) {
    & $tool @args
    if ($LASTEXITCODE -ne 0) { throw "$tool failed with exit code $LASTEXITCODE" }
}
New-Item -Type Directory -Force "$work/classes" | Out-Null
Invoke-BuildTool "$tools/aapt2.exe" compile --dir "$PSScriptRoot/res" -o "$work/res.zip"
Invoke-BuildTool "$tools/aapt2.exe" link -I $platform --manifest "$PSScriptRoot/AndroidManifest.xml" -o "$work/base.apk" "$work/res.zip"
Invoke-BuildTool "$jdk/bin/javac.exe" --release 17 "-Xlint:unchecked" -classpath $platform -d "$work/classes" (Get-ChildItem "$PSScriptRoot/src/*.java").FullName
Invoke-BuildTool "$jdk/bin/jar.exe" cf "$work/app.jar" -C "$work/classes" .
Invoke-BuildTool "$jdk/bin/java.exe" -cp "$tools/lib/d8.jar" com.android.tools.r8.D8 --lib $platform --min-api 26 --output $work "$work/app.jar"
Invoke-BuildTool "$jdk/bin/jar.exe" uf "$work/base.apk" -C $work classes.dex
Invoke-BuildTool "$tools/zipalign.exe" -f 4 "$work/base.apk" "$work/aligned.apk"
try {
    if ($CreateSigningKey) {
        if (Test-Path $keys) { throw "Signing folder already exists. Build without -CreateSigningKey." }
        New-Item -Type Directory $keys | Out-Null
        $env:MS_LIST_SIGN_PASS = [Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
        ConvertTo-SecureString $env:MS_LIST_SIGN_PASS -AsPlainText -Force | ConvertFrom-SecureString | Set-Content "$keys/password.dpapi"
        Invoke-BuildTool "$jdk/bin/keytool.exe" -genkeypair -alias merasamaj -keystore $store -storetype PKCS12 -keyalg RSA -keysize 3072 -validity 10000 -dname 'CN=MeraSamaj list' "-storepass:env" MS_LIST_SIGN_PASS
    } else {
        $secret = Get-Content "$keys/password.dpapi" | ConvertTo-SecureString
        $env:MS_LIST_SIGN_PASS = [System.Net.NetworkCredential]::new('', $secret).Password
    }
    $signer = "$tools/lib/apksigner.jar"
    Invoke-BuildTool "$jdk/bin/java.exe" -jar $signer sign --ks $store --ks-pass env:MS_LIST_SIGN_PASS --out $apk "$work/aligned.apk"
    Invoke-BuildTool "$jdk/bin/java.exe" -jar $signer verify --verbose --print-certs $apk
    $downloads = Join-Path (Split-Path $PSScriptRoot) 'samaj/downloads'
    New-Item -ItemType Directory -Force $downloads | Out-Null
    Copy-Item -LiteralPath $apk -Destination "$downloads/MeraSamaj-list.apk"
    Get-FileHash $apk
} finally {
    Remove-Item Env:MS_LIST_SIGN_PASS -ErrorAction SilentlyContinue
}
