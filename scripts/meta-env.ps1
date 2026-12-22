if (!$env:MDM_META_HOSTS) { $env:MDM_META_HOSTS = '127.0.0.1:15438,localhost:15438' }
if (!$env:MDM_META_KEY) {
    if (!(Test-Path .local/meta.key)) {
        $key = New-Object byte[] 32
        $rng = [Security.Cryptography.RandomNumberGenerator]::Create()
        try { $rng.GetBytes($key) } finally { $rng.Dispose() }
        $stream = [IO.File]::Open((Join-Path $PWD '.local/meta.key'),[IO.FileMode]::CreateNew)
        $encoded = [Text.Encoding]::ASCII.GetBytes([Convert]::ToBase64String($key))
        try { $stream.Write($encoded,0,$encoded.Length) } finally { $stream.Dispose() }
    }
    $env:MDM_META_KEY = (Get-Content .local/meta.key -Raw).Trim()
}
