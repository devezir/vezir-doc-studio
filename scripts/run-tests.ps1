$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
Set-Location $repoRoot

Write-Output '=== 1) i18n parity check ==='
python scripts/check-i18n.py
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Output '=== 2) Compile debug + unit test classes ==='
if (Test-Path 'C:\Users\Vezir\tools\jdk-21') {
    $env:JAVA_HOME = 'C:\Users\Vezir\tools\jdk-21'
    $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
}
.\gradlew.bat :app:compileDebugJavaWithJavac :app:compileDebugUnitTestJavaWithJavac "-Pandroid.overridePathCheck=true" --no-daemon
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Output '=== 3) Run JUnit 4 suite from ASCII temp dir ==='
$tmp = Join-Path $env:TEMP 'vezir_junit_suite'
if (Test-Path $tmp) { Remove-Item -Recurse -Force $tmp }
New-Item -ItemType Directory -Force -Path $tmp | Out-Null
try {
    $junitJar = (Get-ChildItem "$env:USERPROFILE\.gradle\caches" -Recurse -Filter 'junit-4.13.2.jar' | Select-Object -First 1).FullName
    $hamJar = (Get-ChildItem "$env:USERPROFILE\.gradle\caches" -Recurse -Filter 'hamcrest-core-1.3.jar' | Select-Object -First 1).FullName
    if (-not $junitJar -or -not $hamJar) {
        throw 'JUnit 4 / hamcrest jars not found in Gradle cache.'
    }
    robocopy 'app\build\intermediates\javac\debug\compileDebugJavaWithJavac\classes' $tmp /E /NFL /NDL /NJH /NJS /NC /NS | Out-Null
    robocopy 'app\build\intermediates\javac\debugUnitTest\compileDebugUnitTestJavaWithJavac\classes' $tmp /E /NFL /NDL /NJH /NJS /NC /NS | Out-Null

    $classes = @(
        'com.vezir.docstudio.engine.EngineCoreTest',
        'com.vezir.docstudio.engine.OcrPolicyTest',
        'com.vezir.docstudio.engine.ExportNamingTest',
        'com.vezir.docstudio.engine.TiffRoundTripTest',
        'com.vezir.docstudio.engine.PageGeometryTest',
        'com.vezir.docstudio.engine.PaperSizeAndSpecTest',
        'com.vezir.docstudio.engine.BlankPageDetectorTest',
        'com.vezir.docstudio.engine.PageRangeParserTest',
        'com.vezir.docstudio.engine.StudioModuleFilterTest',
        'com.vezir.docstudio.engine.NupLayoutTest',
        'com.vezir.docstudio.engine.SessionCodecTest',
        'com.vezir.docstudio.engine.ToneAdjusterTest',
        'com.vezir.docstudio.engine.TessdataIntegrityTest',
        'com.vezir.docstudio.engine.LogSanitizerTest',
        'com.vezir.docstudio.engine.UserPresetCodecTest',
        'com.vezir.docstudio.engine.StorageEstimateTest',
        'com.vezir.docstudio.ui.editor.EditorSessionStateTest'
    )
    java -cp "$tmp;$junitJar;$hamJar" org.junit.runner.JUnitCore @classes
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Remove-Item -Recurse -Force -ErrorAction SilentlyContinue $tmp
}
