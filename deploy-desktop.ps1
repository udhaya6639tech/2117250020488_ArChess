$ErrorActionPreference = "Stop"

$projectDir    = "C:\Users\DELL\Desktop\AR_CHESS_JAVA"
$mvnCmd        = "C:\Users\DELL\Downloads\apache-maven-3.10.0-bin\apache-maven-3.10.0\bin\mvn.cmd"
$standaloneJar = "C:\Users\DELL\Desktop\AR_CHESS_JAVA.jar"
$standaloneLnk = "C:\Users\DELL\Desktop\AR CHESS - Standalone.lnk"
$destDir       = "C:\Users\DELL\Desktop\AR_CHESS_LATEST"
$destJar       = Join-Path $destDir "AR_CHESS_JAVA.jar"
$destIco       = Join-Path $destDir "ar_chess.ico"
$origIco       = "C:\Users\DELL\Desktop\AR_CHESS\ar_chess.ico"
$lnkPath       = "C:\Users\DELL\Desktop\AR CHESS - Latest.lnk"

# 1. Timestamped backups BEFORE Maven package updates Desktop & AR_CHESS_LATEST JARs
if (!(Test-Path $destDir)) {
    New-Item -ItemType Directory -Path $destDir -Force | Out-Null
}
$ts = Get-Date -Format "yyyyMMdd_HHmmss"
if (Test-Path $standaloneJar) {
    $standaloneBackup = Join-Path $destDir "AR_CHESS_JAVA_STANDALONE_BACKUP_${ts}.jar"
    Copy-Item $standaloneJar -Destination $standaloneBackup -Force
    Write-Host "[Auto-Release] Backed up previous standalone JAR -> $standaloneBackup"
}
if (Test-Path $destJar) {
    $backupJar = Join-Path $destDir "AR_CHESS_JAVA_BACKUP_${ts}.jar"
    Copy-Item $destJar -Destination $backupJar -Force
    Write-Host "[Auto-Release] Backed up previous latest JAR -> $backupJar"
}

# 2. Build & auto-deploy via Maven 3.10.0 (offline)
Set-Location $projectDir
& $mvnCmd clean test package -o
if ($LASTEXITCODE -ne 0) {
    throw "Maven build failed with exit code $LASTEXITCODE"
}

# 3. Ensure icon & permanent shortcuts
if (!(Test-Path $destIco) -and (Test-Path $origIco)) {
    Copy-Item $origIco -Destination $destIco -Force
}

$wsh = New-Object -ComObject WScript.Shell

$scLatest = $wsh.CreateShortcut($lnkPath)
$scLatest.TargetPath = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot\bin\javaw.exe"
$scLatest.Arguments = '-jar "C:\Users\DELL\Desktop\AR_CHESS_LATEST\AR_CHESS_JAVA.jar"'
$scLatest.WorkingDirectory = "C:\Users\DELL\Desktop\AR_CHESS_LATEST"
$scLatest.IconLocation = "C:\Users\DELL\Desktop\AR_CHESS_LATEST\ar_chess.ico,0"
$scLatest.Description = "AR Chess - Latest Build"
$scLatest.Save()

$scStandalone = $wsh.CreateShortcut($standaloneLnk)
$scStandalone.TargetPath = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot\bin\javaw.exe"
$scStandalone.Arguments = '-jar "C:\Users\DELL\Desktop\AR_CHESS_JAVA.jar"'
$scStandalone.WorkingDirectory = "C:\Users\DELL\Desktop"
$scStandalone.IconLocation = "C:\Users\DELL\Desktop\AR_CHESS_LATEST\ar_chess.ico,0"
$scStandalone.Description = "AR Chess - Standalone Single-File Executable"
$scStandalone.Save()

$standaloneItem = Get-Item $standaloneJar
$jarItem = Get-Item $destJar
Write-Host "[Auto-Release] Deployed standalone JAR: $($standaloneItem.FullName) ($($standaloneItem.Length) bytes | $($standaloneItem.LastWriteTime))"
Write-Host "[Auto-Release] Deployed latest JAR: $($jarItem.FullName) ($($jarItem.Length) bytes | $($jarItem.LastWriteTime))"
Write-Host "[Auto-Release] Shortcuts verified: $standaloneLnk, $lnkPath"
