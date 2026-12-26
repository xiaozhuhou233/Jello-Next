# Windows 10 1809+ local media controls. Only fixed commands and integer offsets enter this pipe.
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.UTF8Encoding]::new($false)
Add-Type -AssemblyName System.Runtime.WindowsRuntime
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
$manager = Wait-MediaOperation $managerType::RequestAsync() $managerType
$lastKey = ''
while ($null -ne ($cmd = [Console]::ReadLine())) {
    try {
        $session = $manager.GetSessions() | Where-Object {
            $_.SourceAppUserModelId -match '^(Spotify(\.exe)?|SpotifyAB\.SpotifyMusic_[a-z0-9]+!Spotify)$'
        } | Select-Object -First 1
        if ($null -eq $session) {
            $lastKey = ''
            [Console]::WriteLine((@{status='idle'} | ConvertTo-Json -Compress))
            continue
        }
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
        $data = @{
            status='connected'; playing=$playing; title=$meta.Title; artist=$meta.Artist; album=$meta.AlbumTitle
            duration=[long]$time.EndTime.TotalMilliseconds; position=[long]$position
            seekable=$info.Controls.IsPlaybackPositionEnabled; rejected=!$ok
        }
        $key = $meta.Title + '|' + $meta.Artist + '|' + $meta.AlbumTitle
        if ($key -cne $lastKey) {
            try { $data.cover = Read-Cover $meta.Thumbnail } catch { $data.cover = '' }
            $lastKey = $key
        }
        [Console]::WriteLine(($data | ConvertTo-Json -Compress))
    } catch { [Console]::WriteLine((@{status='error'} | ConvertTo-Json -Compress)) }
}
