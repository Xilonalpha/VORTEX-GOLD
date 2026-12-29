$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot -Parent)
$v = '8.10.2'
$expected = '31c55713e40233a8303827ceb42ca48a47267a0ad4bab9177123121e71524c26'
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
