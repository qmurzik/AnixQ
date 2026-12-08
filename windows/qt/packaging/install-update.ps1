$ErrorActionPreference = 'Stop'
$archive = $env:ANIXQ_UPDATE_ARCHIVE
$version = $env:ANIXQ_UPDATE_VERSION
$download = Split-Path -LiteralPath $archive
$stage = $null
try {
    if ($version -notmatch '^\d+\.\d+\.\d+$') { throw 'Invalid version' }
    if ((Get-FileHash -LiteralPath $archive -Algorithm SHA256).Hash -ne $env:ANIXQ_UPDATE_SHA256) {
        throw 'Invalid archive hash'
    }
    $versions = Join-Path $env:LOCALAPPDATA 'AnixQ\versions'
    New-Item -ItemType Directory -Force -Path $versions | Out-Null
    $stage = Join-Path $versions ([Guid]::NewGuid().ToString())
    New-Item -ItemType Directory -Path $stage | Out-Null
    Expand-Archive -LiteralPath $archive -DestinationPath $stage
    $candidate = Join-Path $stage 'AnixQ'
    foreach ($path in @('AnixQ.exe','anixq-service.exe','libmpv-2.dll','platforms\qwindows.dll')) {
        if (!(Test-Path -LiteralPath (Join-Path $candidate $path) -PathType Leaf)) { throw 'Incomplete archive' }
    }
    Wait-Process -Id ([int]$env:ANIXQ_UPDATE_PID) -Timeout 15 -ErrorAction SilentlyContinue
    $target = Join-Path $versions $version
    if (Test-Path -LiteralPath $target) {
        $target += '-' + [Guid]::NewGuid().ToString('N').Substring(0,8)
    }
    [IO.Directory]::Move($candidate, $target)
    Start-Process -FilePath (Join-Path $target 'AnixQ.exe') -WorkingDirectory $target
} catch {
    $message = 'AnixQ update failed. You can reopen your previous AnixQ.exe.'
    try {
        Add-Type -AssemblyName System.Windows.Forms
        [System.Windows.Forms.MessageBox]::Show($message, 'AnixQ') | Out-Null
    } catch {}
} finally {
    if ($stage) { Remove-Item -LiteralPath $stage -Recurse -Force -ErrorAction SilentlyContinue }
    Remove-Item -LiteralPath $download -Recurse -Force -ErrorAction SilentlyContinue
}
