$ErrorActionPreference = 'Stop'
function Run($exe, [string[]] $a) { & $exe @a; if ($LASTEXITCODE -ne 0) { throw "$exe failed" } }
$bin = Join-Path $env:JAVA_HOME 'bin'
$bt = Join-Path $env:ANDROID_HOME 'build-tools/35.0.1'
$jar = Join-Path $env:ANDROID_HOME 'platforms/android-35/android.jar'
$stage = (Get-ChildItem build/android -Directory | Select-Object -First 1).FullName
$out = Join-Path (Get-Location) 'dist/check'
New-Item -ItemType Directory -Force "$out/classes" | Out-Null
$src = (Get-ChildItem android/test-device -Recurse -Filter *.java -File).FullName
Run "$bin/jar.exe" @('cf', "$out/app.jar", '-C', "$stage/classes", '.')
Run "$bin/javac.exe" (@('--release', '8', '-encoding', 'UTF-8', '-classpath', "$jar;$out/app.jar;$stage/chaquopy.jar", '-d', "$out/classes") + $src)
$cls = (Get-ChildItem "$out/classes" -Recurse -Filter *.class -File).FullName
Run "$bin/java.exe" (@('-cp', "$bt/lib/d8.jar", 'com.android.tools.r8.D8', '--lib', $jar, '--classpath', "$out/app.jar", '--min-api', '26', '--output', $out) + $cls)
Run "$bt/aapt2.exe" @('link', '-I', $jar, '--manifest', 'android/test-device/AndroidManifest.xml', '-o', "$out/raw.apk")
Run 'python' @('-c', 'import sys,zipfile; z=zipfile.ZipFile(sys.argv[1],"a"); z.write(sys.argv[2],"classes.dex"); z.close()', "$out/raw.apk", "$out/classes.dex")
Run "$bt/zipalign.exe" @('-f', '4', "$out/raw.apk", "$out/aligned.apk")
Run "$bin/java.exe" @('-jar', "$bt/lib/apksigner.jar", 'sign', '--ks', 'build/android/preview.keystore', '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--v4-signing-enabled', 'false', '--out', "$out/check.apk", "$out/aligned.apk")
