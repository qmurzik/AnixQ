param(
    [string]$Output = "dist",
    [string]$QtPath = $env:QT_ROOT_DIR
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
if (!$QtPath) { throw 'Set QT_ROOT_DIR to the Qt 6.8 MSVC x64 directory.' }

$project = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$windows = Split-Path $project
$native = Join-Path $windows 'native'
$Output = [IO.Path]::GetFullPath($Output)
New-Item -ItemType Directory -Force $Output | Out-Null
$build = Join-Path $Output 'build'
$mpv = Join-Path $Output 'mpv'
$stage = Join-Path $Output 'AnixQ'
$bundle = Join-Path $Output 'AnixQ-Qt-Windows-x64.zip'
$mpvZip = Join-Path $Output 'mpv.zip'
$mpvRelease = 'https://github.com/mpv-player/mpv/releases/download/v0.42.0/libmpv-v0.42.0-x86_64-w64-mingw32-lgpl.zip'

function Invoke-Checked {
    param([string]$Program, [string[]]$Arguments)
    & $Program @Arguments
    if ($LASTEXITCODE -ne 0) { throw "$Program exited with code $LASTEXITCODE" }
}

if (!(Test-Path $mpvZip)) { Invoke-WebRequest $mpvRelease -OutFile $mpvZip }
Expand-Archive $mpvZip -DestinationPath $mpv -Force
$env:CARGO_TARGET_DIR = Join-Path $Output 'rust'
Invoke-Checked cargo @('build', '--locked', '--release', '--manifest-path', (Join-Path $native 'Cargo.toml'), '--bin', 'anixq-service')
Invoke-Checked cmake @('-S', $project, '-B', $build, '-A', 'x64', "-DCMAKE_PREFIX_PATH=$QtPath", "-DMPV_INCLUDE_DIR=$mpv/include")
Invoke-Checked cmake @('--build', $build, '--config', 'Release', '--parallel')

New-Item -ItemType Directory -Force $stage | Out-Null
Copy-Item "$build/bin/Release/AnixQ.exe", "$env:CARGO_TARGET_DIR/release/anixq-service.exe", "$mpv/libmpv-2.dll" $stage -Force
Invoke-Checked "$QtPath/bin/windeployqt.exe" @('--release', '--qmldir', "$project/qml", '--no-translations', '--dir', $stage, "$stage/AnixQ.exe")
$licenses = Join-Path $stage 'Licenses'
New-Item -ItemType Directory -Force $licenses | Out-Null
Copy-Item "$mpv/LICENSE.LGPL" "$licenses/mpv-LICENSE.LGPL"
Copy-Item "$windows/src/licenses/YummyTV-*" $licenses
$qtLicense = Join-Path $QtPath 'LICENSES'
if (Test-Path $qtLicense) {
    Copy-Item $qtLicense "$licenses/Qt" -Recurse -Force
} else {
    Invoke-WebRequest 'https://code.qt.io/cgit/qt/qtbase.git/plain/LICENSES/LGPL-3.0-only.txt?h=v6.8.3' -OutFile "$licenses/Qt-LGPL-3.0.txt"
}
Copy-Item "$project/README.md", "$project/IMPROVEMENTS.md" $stage
Compress-Archive -Path $stage -DestinationPath $bundle -Force
Write-Output $bundle
