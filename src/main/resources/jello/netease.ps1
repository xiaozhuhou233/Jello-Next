# Windows 10/11 NetEase Cloud Music (cloudmusic.exe) desktop playback bridge.
# Primary: WinRT SMTC session (exact ms timeline, cover thumbnail, play/pause/prev/next/seek).
# Fallback: Win32 OrpheusBrowserHost window title (works even when minimized to system tray!)
#           + local NetEase 3.x playingList & 2.x history metadata (songId, duration, album, coverUrl).
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
[Console]::InputEncoding = [Text.UTF8Encoding]::new($false)
Add-Type -AssemblyName System.Runtime.WindowsRuntime

$win32Loaded = $false
try {
    Add-Type -TypeDefinition @"
using System;
using System.Text;
using System.Collections.Generic;
using System.Runtime.InteropServices;

public static class NcmWin32 {
    public delegate bool EnumProc(IntPtr hWnd, IntPtr lParam);
    [DllImport("user32.dll")]
    public static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);
    [DllImport("user32.dll")]
    public static extern bool EnumWindows(EnumProc lpEnumFunc, IntPtr lParam);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    public static extern int GetWindowText(IntPtr hWnd, StringBuilder lpString, int nMaxCount);
    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    public static extern int GetClassName(IntPtr hWnd, StringBuilder lpClassName, int nMaxCount);
    [DllImport("user32.dll")]
    public static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint lpdwProcessId);

    public static void Tap(byte vk) {
        keybd_event(vk, 0, 0, UIntPtr.Zero);
        keybd_event(vk, 0, 2, UIntPtr.Zero);
    }

    public static string FindNeteaseTitle(uint[] pids) {
        if (pids == null || pids.Length == 0) return "";
        var pidSet = new HashSet<uint>(pids);
        string hostTitle = "";
        string iconTitle = "";
        string fallbackTitle = "";
        EnumWindows((h, l) => {
            uint pid;
            GetWindowThreadProcessId(h, out pid);
            if (!pidSet.Contains(pid)) return true;
            var sb = new StringBuilder(512);
            int len = GetWindowText(h, sb, 512);
            if (len <= 0) return true;
            string title = sb.ToString().Trim();
            if (title.Length == 0) return true;
            var clsSb = new StringBuilder(128);
            GetClassName(h, clsSb, 128);
            string cls = clsSb.ToString();
            if (cls == "OrpheusBrowserHost") {
                hostTitle = title;
                return false;
            }
            if (cls == "icon" && iconTitle.Length == 0) {
                iconTitle = title;
            } else if (fallbackTitle.Length == 0 && cls != "DesktopLyrics" && cls != "MiniPlayer"
                    && cls != "IME" && cls != "MSCTFIME UI" && !cls.Contains("GDI+")) {
                fallbackTitle = title;
            }
            return true;
        }, IntPtr.Zero);
        if (hostTitle.Length > 0) return hostTitle;
        if (iconTitle.Length > 0) return iconTitle;
        return fallbackTitle;
    }
}
"@ -ErrorAction SilentlyContinue
    $win32Loaded = $true
} catch {}

$smtcReady = $false
$manager = $null
$propertiesType = $null
$asTask = $null
try {
    $managerType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager,Windows.Media.Control,ContentType=WindowsRuntime]
    $propertiesType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties,Windows.Media.Control,ContentType=WindowsRuntime]
    $asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
        $_.Name -eq 'AsTask' -and $_.IsGenericMethodDefinition -and $_.GetParameters().Length -eq 1 -and
        $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation' + [char]96 + '1'
    } | Select-Object -First 1
    if ($null -ne $asTask) {
        $reqTask = $asTask.MakeGenericMethod($managerType).Invoke($null, @($managerType::RequestAsync()))
        if ($reqTask.Wait(3500)) {
            $manager = $reqTask.Result
            $smtcReady = ($null -ne $manager)
        }
    }
} catch {}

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

$playingListPath = Join-Path $env:LOCALAPPDATA 'Netease\CloudMusic\webdata\file\playingList'
$historyPath = Join-Path $env:LOCALAPPDATA 'Netease\CloudMusic\webdata\file\history'
$cachedPlayMtime = [DateTime]::MinValue
$cachedPlayItems = @()
$cachedHistoryMtime = [DateTime]::MinValue
$cachedHistoryItems = @()

function Match-TrackList($items, [string]$tNorm, [string]$aNorm, [int]$maxScan) {
    if ($null -eq $items -or $items.Length -eq 0) { return $null }
    $limit = [Math]::Min($maxScan, $items.Length)
    $fallback = $null
    for ($i = 0; $i -lt $limit; $i++) {
        $entry = $items[$i]
        $tr = if ($null -ne $entry.track) { $entry.track } else { $entry }
        if ($null -eq $tr -or $null -eq $tr.name) { continue }
        $name = ([string]$tr.name).Trim()
        if ($name.ToLowerInvariant() -ne $tNorm) { continue }

        $picUrl = ''
        $albName = ''
        if ($null -ne $tr.album) {
            if ($null -ne $tr.album.picUrl) { $picUrl = [string]$tr.album.picUrl }
            if ($null -ne $tr.album.name) { $albName = [string]$tr.album.name }
        }
        $dur = 0L
        if ($null -ne $tr.duration) { $dur = [long]$tr.duration }
        $tid = 0L
        if ($null -ne $tr.id) { [void][long]::TryParse([string]$tr.id, [ref]$tid) }
        $candidate = @{ id = $tid; picUrl = $picUrl; album = $albName; duration = $dur }

        if ($aNorm.Length -eq 0 -or $null -eq $tr.artists) {
            return $candidate
        }
        $artNames = ($tr.artists | ForEach-Object { ([string]$_.name).ToLowerInvariant() }) -join ' / '
        $firstA = $aNorm.Split('/')[0].Trim()
        if ($artNames.IndexOf($firstA) -ge 0 -or $aNorm.IndexOf(([string]$tr.artists[0].name).ToLowerInvariant()) -ge 0) {
            return $candidate
        }
        if ($null -eq $fallback) { $fallback = $candidate }
    }
    return $fallback
}

function Lookup-LocalNeteaseTrack([string]$title, [string]$artist) {
    $tNorm = ($title + '').Trim().ToLowerInvariant()
    $aNorm = ($artist + '').Trim().ToLowerInvariant()
    if ($tNorm.Length -eq 0) { return $null }

    # 1) NetEase 3.x playingList ({"list":[{"track":{...}}]})
    try {
        if (Test-Path $playingListPath) {
            $fi = Get-Item $playingListPath -ErrorAction SilentlyContinue
            if ($null -ne $fi -and $fi.Length -le 12582912) {
                if ($fi.LastWriteTimeUtc -ne $script:cachedPlayMtime) {
                    $raw = [System.IO.File]::ReadAllText($playingListPath, [Text.UTF8Encoding]::new($false))
                    $parsed = $raw | ConvertFrom-Json -ErrorAction SilentlyContinue
                    if ($null -ne $parsed -and $null -ne $parsed.list) {
                        $script:cachedPlayItems = @($parsed.list)
                    } else {
                        $script:cachedPlayItems = @()
                    }
                    $script:cachedPlayMtime = $fi.LastWriteTimeUtc
                }
                $hit = Match-TrackList $script:cachedPlayItems $tNorm $aNorm 400
                if ($null -ne $hit) { return $hit }
            }
        }
    } catch {}

    # 2) NetEase 2.x history ([{"track":{...}}])
    try {
        if (Test-Path $historyPath) {
            $fi = Get-Item $historyPath -ErrorAction SilentlyContinue
            if ($null -ne $fi -and $fi.Length -le 8388608) {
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
                $hit = Match-TrackList $script:cachedHistoryItems $tNorm $aNorm 50
                if ($null -ne $hit) { return $hit }
            }
        }
    } catch {}
    return $null
}

$cnIdleTitle = [string]([char]0x7F51 + [char]0x6613 + [char]0x4E91 + [char]0x97F3 + [char]0x4E50)
$lastKey = ''
$lastTitleStartMs = 0L
$fallbackPlaying = $false

while ($null -ne ($cmd = [Console]::ReadLine())) {
    try {
        $session = $null
        if ($smtcReady -and $null -ne $manager) {
            $session = $manager.GetSessions() | Where-Object {
                $_.SourceAppUserModelId -match '(cloudmusic|netease|orpheus|1F8B0F94\.122165AE053F)'
            } | Select-Object -First 1
        }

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
                if ([string]::IsNullOrWhiteSpace($albumStr) -and $localInfo.album) { $albumStr = [string]$localInfo.album }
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

        # Fallback for NetEase 2.x/3.x builds without SMTC (including minimized-to-tray OrpheusBrowserHost!):
        $procs = @(Get-Process -Name 'cloudmusic' -ErrorAction SilentlyContinue)
        if ($procs.Length -eq 0) {
            $lastKey = ''
            [Console]::WriteLine((@{status='idle'} | ConvertTo-Json -Compress))
            continue
        }

        $winTitle = ''
        if ($win32Loaded) {
            $pids = [uint32[]]@($procs | ForEach-Object { [uint32]$_.Id })
            $winTitle = [NcmWin32]::FindNeteaseTitle($pids)
        }
        if ([string]::IsNullOrWhiteSpace($winTitle)) {
            $vis = $procs | Where-Object { ![string]::IsNullOrWhiteSpace($_.MainWindowTitle) } | Select-Object -First 1
            if ($null -ne $vis) { $winTitle = $vis.MainWindowTitle.Trim() }
        }

        if ([string]::IsNullOrWhiteSpace($winTitle) -or $winTitle -eq $cnIdleTitle -or $winTitle -eq 'NetEase Cloud Music') {
            $lastKey = ''
            [Console]::WriteLine((@{status='idle'} | ConvertTo-Json -Compress))
            continue
        }

        if ($win32Loaded) {
            switch -Regex ($cmd) {
                '^play$'     { [NcmWin32]::Tap(0xB3); $fallbackPlaying = $true }
                '^pause$'    { [NcmWin32]::Tap(0xB3); $fallbackPlaying = $false }
                '^previous$' { [NcmWin32]::Tap(0xB1) }
                '^next$'     { [NcmWin32]::Tap(0xB0) }
            }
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
        $albumStr = if ($null -ne $localInfo -and $localInfo.album) { [string]$localInfo.album } else { '' }
        $durMs = if ($null -ne $localInfo -and $localInfo.duration -gt 0) { [long]$localInfo.duration } else { 240000L }
        $posMs = if ($fallbackPlaying) { [Math]::Min($durMs, [Math]::Max(0L, $nowMs - $lastTitleStartMs)) } else { 0L }

        $data = @{
            status='connected'; playing=$fallbackPlaying; title=$titleStr; artist=$artistStr; album=$albumStr
            duration=$durMs; position=$posMs; songId=$songId; coverUrl=$coverUrl
            seekable=$false; rejected=$false
        }
        [Console]::WriteLine(($data | ConvertTo-Json -Compress))
    } catch {
        [Console]::WriteLine((@{status='error'} | ConvertTo-Json -Compress))
    }
}
