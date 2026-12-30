$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$v = '8.11.1'
$expected = 'f397b287023acdba1e9f6fc5ea72d22dd63669d59ed4a289a29b1a76eee151c6'
$homeDir = if ($env:GRADLE_USER_HOME) {$env:GRADLE_USER_HOME} else {Join-Path $HOME '.gradle'}
$cache = Join-Path $homeDir 'vortex-bootstrap'
New-Item -ItemType Directory -Force $cache | Out-Null
$zip = Join-Path $cache "gradle-$v-bin.zip"
$exe = Join-Path $cache "gradle-$v\bin\gradle.bat"
if (!(Test-Path $exe)) {
  if (!(Test-Path $zip)) { Invoke-WebRequest "https://services.gradle.org/distributions/gradle-$v-bin.zip" -OutFile $zip }
  if ((Get-FileHash $zip -Algorithm SHA256).Hash.ToLowerInvariant() -ne $expected) { throw 'Gradle distribution checksum mismatch' }
  Expand-Archive $zip $cache -Force
}
& $exe @args
exit $LASTEXITCODE
