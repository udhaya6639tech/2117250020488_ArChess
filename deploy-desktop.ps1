$ErrorActionPreference = "Stop"

$projectDir = "C:\Users\DELL\Desktop\AR_CHESS_JAVA"
$mvnCmd     = "C:\Users\DELL\Downloads\apache-maven-3.10.0-bin\apache-maven-3.10.0\bin\mvn.cmd"
$destDir    = "C:\Users\DELL\Desktop\AR_CHESS_LATEST"
$destJar    = Join-Path $destDir "AR_CHESS_JAVA.jar"
$destLib    = Join-Path $destDir "lib"
$destIco    = Join-Path $destDir "ar_chess.ico"
$origIco    = "C:\Users\DELL\Desktop\AR_CHESS\ar_chess.ico"
$lnkPath    = "C:\Users\DELL\Desktop\AR CHESS - Latest.lnk"

# 1. Timestamped backup BEFORE Maven package updates AR_CHESS_LATEST\AR_CHESS_JAVA.jar
if (!(Test-Path $destDir)) {
    New-Item -ItemType Directory -Path $destDir -Force | Out-Null
}
if (Test-Path $destJar) {
    $ts = Get-Date -Format "yyyyMMdd_HHmmss"
    $backupJar = Join-Path $destDir "AR_CHESS_JAVA_BACKUP_${ts}.jar"
    Copy-Item $destJar -Destination $backupJar -Force
    Write-Host "[Auto-Release] Backed up previous JAR -> $backupJar"
}

# 2. Build & auto-deploy via Maven 3.10.0 (offline)
Set-Location $projectDir
& $mvnCmd clean test package -o
if ($LASTEXITCODE -ne 0) {
    throw "Maven build failed with exit code $LASTEXITCODE"
}

# 3. Ensure icon & permanent shortcut
if (!(Test-Path $destIco) -and (Test-Path $origIco)) {
    Copy-Item $origIco -Destination $destIco -Force
}

$wsh = New-Object -ComObject WScript.Shell
$sc = $wsh.CreateShortcut($lnkPath)
$sc.TargetPath = "C:\Program Files\Eclipse Adoptium\jdk-21.0.13.9-hotspot\bin\javaw.exe"
$sc.Arguments = '-jar "C:\Users\DELL\Desktop\AR_CHESS_LATEST\AR_CHESS_JAVA.jar"'
$sc.WorkingDirectory = "C:\Users\DELL\Desktop\AR_CHESS_LATEST"
$sc.IconLocation = "C:\Users\DELL\Desktop\AR_CHESS_LATEST\ar_chess.ico,0"
$sc.Description = "AR Chess - Latest Build"
$sc.Save()

$jarItem = Get-Item $destJar
Write-Host "[Auto-Release] Deployed JAR: $($jarItem.FullName) ($($jarItem.Length) bytes | $($jarItem.LastWriteTime))"
Write-Host "[Auto-Release] Shortcut verified: $lnkPath"
