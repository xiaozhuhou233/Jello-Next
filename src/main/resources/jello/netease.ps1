# Windows 10/11 NetEase Cloud Music (cloudmusic.exe) desktop playback bridge.
# Primary: WinRT SMTC session (exact ms timeline, cover thumbnail, play/pause/prev/next/seek).
# Fallback: cloudmusic.exe window title + local NetEase webdata history/queue songId & media keys.
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
Add-Type -AssemblyName System.Runtime.WindowsRuntime

$mediaKeyTypeLoaded = $false
try {
    Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
public static class NcmMediaKeys {
    [DllImport("user32.dll")]
    public static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);
    public static void Tap(byte vk) {
        keybd_event(vk, 0, 0, UIntPtr.Zero);
        keybd_event(vk, 0, 2, UIntPtr.Zero);
    }
}
"@ -ErrorAction SilentlyContinue
    $mediaKeyTypeLoaded = $true
} catch {}

$managerType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager,Windows.Media.Control,ContentType=WindowsRuntime]
$propertiesType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties,Windows.Media.Control,ContentType=WindowsRuntime]
$asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and $_.GetParameters().Length -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation' + [char]96 + '1'
} | Select-Object -First 1

function Wait-MediaOperation($operation, [Type]$type) {
    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($operation))
    if (!$task.Wait(3500)) { throw 'Operation timed out' }
    $task.Result
}

function Read-Cover($thumbnail) {
    if ($null -eq $thumbnail) { return '' }
    $stream = Wait-MediaOperation $thumbnail.OpenReadAsync() ([Windows.Storage.Streams.IRandomAccessStreamWithContentType,Windows.Storage.Streams,ContentType=WindowsRuntime])
    try {
        $random = [Windows.Storage.Streams.IRandomAccessStream,Windows.Storage.Streams,ContentType=WindowsRuntime]
        $length = $random.GetProperty('Size').GetValue($stream)
        if ($length -gt 2097152) { return '' }
        $reader = [Windows.Storage.Streams.DataReader,Windows.Storage.Streams,ContentType=WindowsRuntime]::new($random.GetMethod('GetInputStreamAt').Invoke($stream, @([uint64]0)))
        $size = Wait-MediaOperation $reader.LoadAsync([uint32]$length) ([uint32])
        $bytes = [byte[]]::new($size)
        $reader.ReadBytes($bytes)
        [Convert]::ToBase64String($bytes)
    } finally {
        if ($null -ne $reader) { $reader.Dispose() }
        [void][Runtime.InteropServices.Marshal]::ReleaseComObject($stream)
    }
}

$historyPath = Join-Path $env:LOCALAPPDATA 'Netease\CloudMusic\webdata\file\history'
$cachedHistoryMtime = [DateTime]::MinValue
$cachedHistoryItems = @()

function Lookup-LocalNeteaseTrack([string]$title, [string]$artist) {
    try {
        if (!(Test-Path $historyPath)) { return $null }
        $fi = Get-Item $historyPath -ErrorAction SilentlyContinue
        if ($null -eq $fi -or $fi.Length -gt 8388608) { return $null }
        if ($fi.LastWriteTimeUtc -ne $script:cachedHistoryMtime) {
            $raw = [System.IO.File]::ReadAllText($historyPath, [Text.UTF8Encoding]::new($false))
            $parsed = $raw | ConvertFrom-Json -ErrorAction SilentlyContinue
            if ($parsed -is [System.Array]) {
                $script:cachedHistoryItems = $parsed
            } else {
                $script:cachedHistoryItems = @()
            }
            $script:cachedHistoryMtime = $fi.LastWriteTimeUtc
        }
        $tNorm = ($title + '').Trim().ToLowerInvariant()
        $aNorm = ($artist + '').Trim().ToLowerInvariant()
        $limit = [Math]::Min(25, $script:cachedHistoryItems.Length)
        for ($i = 0; $i -lt $limit; $i++) {
            $entry = $script:cachedHistoryItems[$i]
            $tr = $entry.track
            if ($null -eq $tr) { continue }
            $name = ($tr.name + '').Trim()
            if ($name.ToLowerInvariant() -ne $tNorm) { continue }
            $artMatch = $true
            if ($aNorm.Length -gt 0 -and $null -ne $tr.artists) {
                $artNames = ($tr.artists | ForEach-Object { ($_.name + '').ToLowerInvariant() }) -join ' '
                if ($artNames.IndexOf($aNorm.Split('/')[0].Trim()) -lt 0 -and $aNorm.IndexOf(($tr.artists[0].name + '').ToLowerInvariant()) -lt 0) {
                    $artMatch = $false
                }
            }
            if ($artMatch) {
                $picUrl = ''
                if ($null -ne $tr.album -and $null -ne $tr.album.picUrl) { $picUrl = [string]$tr.album.picUrl }
                $dur = 0L
                if ($null -ne $tr.duration) { $dur = [long]$tr.duration }
                return @{ id = [long]$tr.id; picUrl = $picUrl; duration = $dur }
            }
        }
    } catch {}
    return $null
}

$manager = Wait-MediaOperation $managerType::RequestAsync() $managerType
$lastKey = ''
$lastTitleStartMs = 0L
$fallbackPlaying = $false

while ($null -ne ($cmd = [Console]::ReadLine())) {
    try {
        $session = $manager.GetSessions() | Where-Object {
            $_.SourceAppUserModelId -match '(cloudmusic|netease|orpheus|1F8B0F94\.122165AE053F)'
        } | Select-Object -First 1

        if ($null -ne $session) {
            $ok = $true
            switch -Regex ($cmd) {
                '^play$'     { $ok = Wait-MediaOperation $session.TryPlayAsync() ([bool]) }
                '^pause$'    { $ok = Wait-MediaOperation $session.TryPauseAsync() ([bool]) }
                '^previous$' { $ok = Wait-MediaOperation $session.TrySkipPreviousAsync() ([bool]) }
                '^next$'     { $ok = Wait-MediaOperation $session.TrySkipNextAsync() ([bool]) }
                '^seek:([0-9]{1,10})$' { $ok = Wait-MediaOperation $session.TryChangePlaybackPositionAsync(([long]$Matches[1] * 10000)) ([bool]) }
            }
            $meta = Wait-MediaOperation $session.TryGetMediaPropertiesAsync() $propertiesType
            $info = $session.GetPlaybackInfo()
            $time = $session.GetTimelineProperties()
            $position = $time.Position.TotalMilliseconds
            $playing = $info.PlaybackStatus.ToString() -eq 'Playing'
            if ($playing -and $time.LastUpdatedTime.Year -gt 2000) {
                $position += [Math]::Max(0.0, ([DateTimeOffset]::Now - $time.LastUpdatedTime).TotalMilliseconds)
            }
            $titleStr = [string]$meta.Title
            $artistStr = [string]$meta.Artist
            $albumStr = [string]$meta.AlbumTitle
            $durMs = [long]$time.EndTime.TotalMilliseconds
            $songId = 0L
            $coverUrl = ''
            $localInfo = Lookup-LocalNeteaseTrack $titleStr $artistStr
            if ($null -ne $localInfo) {
                $songId = [long]$localInfo.id
                $coverUrl = [string]$localInfo.picUrl
                if ($durMs -le 0 -and $localInfo.duration -gt 0) { $durMs = [long]$localInfo.duration }
            }
            $data = @{
                status='connected'; playing=$playing; title=$titleStr; artist=$artistStr; album=$albumStr
                duration=$durMs; position=[long]$position; songId=$songId; coverUrl=$coverUrl
                seekable=$info.Controls.IsPlaybackPositionEnabled; rejected=!$ok
            }
            $key = $titleStr + '|' + $artistStr + '|' + $albumStr
            if ($key -cne $lastKey) {
                try { $data.cover = Read-Cover $meta.Thumbnail } catch { $data.cover = '' }
                $lastKey = $key
            }
            [Console]::WriteLine(($data | ConvertTo-Json -Compress))
            continue
        }

        # Fallback for older NetEase Cloud Music 2.x desktop builds without SMTC enabled:
        # Read cloudmusic.exe window title ("Song Title - Artist") and send OS media keys on commands.
        $proc = Get-Process -Name 'cloudmusic' -ErrorAction SilentlyContinue | Where-Object {
            ![string]::IsNullOrWhiteSpace($_.MainWindowTitle)
        } | Select-Object -First 1

        if ($null -eq $proc) {
            $lastKey = ''
            [Console]::WriteLine((@{status='idle'} | ConvertTo-Json -Compress))
            continue
        }

        if ($mediaKeyTypeLoaded) {
            switch -Regex ($cmd) {
                '^play$'     { [NcmMediaKeys]::Tap(0xB3); $fallbackPlaying = $true }
                '^pause$'    { [NcmMediaKeys]::Tap(0xB3); $fallbackPlaying = $false }
                '^previous$' { [NcmMediaKeys]::Tap(0xB1) }
                '^next$'     { [NcmMediaKeys]::Tap(0xB0) }
            }
        }

        $winTitle = $proc.MainWindowTitle.Trim()
        if ($winTitle -eq '网易云音乐' -or $winTitle -eq 'NetEase Cloud Music') {
            $lastKey = ''
            [Console]::WriteLine((@{status='idle'} | ConvertTo-Json -Compress))
            continue
        }

        $parts = $winTitle -split '\s+-\s+', 2
        $titleStr = $parts[0].Trim()
        $artistStr = if ($parts.Length -ge 2) { $parts[1].Trim() } else { '' }
        $key = 'win|' + $titleStr + '|' + $artistStr
        $nowMs = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
        if ($key -cne $lastKey) {
            $lastKey = $key
            $lastTitleStartMs = $nowMs
            $fallbackPlaying = $true
        }
        $localInfo = Lookup-LocalNeteaseTrack $titleStr $artistStr
        $songId = if ($null -ne $localInfo) { [long]$localInfo.id } else { 0L }
        $coverUrl = if ($null -ne $localInfo) { [string]$localInfo.picUrl } else { '' }
        $durMs = if ($null -ne $localInfo -and $localInfo.duration -gt 0) { [long]$localInfo.duration } else { 240000L }
        $posMs = if ($fallbackPlaying) { [Math]::Min($durMs, [Math]::Max(0L, $nowMs - $lastTitleStartMs)) } else { 0L }

        $data = @{
            status='connected'; playing=$fallbackPlaying; title=$titleStr; artist=$artistStr; album=''
            duration=$durMs; position=$posMs; songId=$songId; coverUrl=$coverUrl
            seekable=$false; rejected=$false
        }
        [Console]::WriteLine(($data | ConvertTo-Json -Compress))
    } catch {
        [Console]::WriteLine((@{status='error'} | ConvertTo-Json -Compress))
    }
}
