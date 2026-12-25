# Downloads the official EasyTier release, checks the three files Campfire uses and gzips them for embedding.
param([Parameter(Mandatory = $true)][string]$Destination)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Net.ServicePointManager]::SecurityProtocol = [Net.ServicePointManager]::SecurityProtocol -bor [Net.SecurityProtocolType]::Tls12
Add-Type -AssemblyName System.IO.Compression.FileSystem

# Version and hashes match Link/Runtime/EasyTierPackage.cs.
$version = '2.6.4'
$hashes = [ordered]@{
    'easytier-core.exe' = 'da7eb2d24b5416f3d3407636949e964a0750e3f9dc53a828cb6799a57ead445d'
    'easytier-cli.exe'  = 'd8783e851e944b44a9b71b39fd02f227ec0a2a82b3165c55ead5dd32dcde53a1'
    'Packet.dll'        = 'c7c03a87eac7243ccbe331554624b18803010b740e311fc8cfddb573096eacac'
}

$github = "https://github.com/EasyTier/EasyTier/releases/download/v$version/easytier-windows-x86_64-v$version.zip"
$sources = @(
    $github,
    "https://gitee.com/easytier/EasyTier/releases/download/v$version/easytier-windows-x86_64-v$version.zip",
    "https://ghfast.top/$github",
    "https://gh-proxy.com/$github"
)

# Get-FileHash is not used: Windows PowerShell started from PowerShell 7 (as on CI) may fail to load it.
function Get-Sha256([string]$Path) {
    $sha = [Security.Cryptography.SHA256]::Create()
    $stream = [IO.File]::OpenRead($Path)
    try { return [BitConverter]::ToString($sha.ComputeHash($stream)).Replace('-', '') }
    finally { $stream.Dispose(); $sha.Dispose() }
}

New-Item -ItemType Directory -Force $Destination | Out-Null
$archive = Join-Path $Destination "easytier-$version.zip"

foreach ($source in $sources) {
    try {
        if (-not (Test-Path $archive)) {
            Write-Host "Downloading $source"
            Invoke-WebRequest $source -OutFile $archive -UseBasicParsing -TimeoutSec 300
        }

        $zip = [IO.Compression.ZipFile]::OpenRead($archive)
        try {
            foreach ($name in $hashes.Keys) {
                $entry = $zip.Entries | Where-Object { $_.Name -eq $name } | Select-Object -First 1
                if (-not $entry) { throw "$name is missing from the archive" }

                $file = Join-Path $Destination $name
                [IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $file, $true)
                if ((Get-Sha256 $file) -ne $hashes[$name]) { throw "$name failed verification" }

                $source_stream = [IO.File]::OpenRead($file)
                $target_stream = [IO.File]::Create("$file.gz")
                $gzip = New-Object IO.Compression.GZipStream($target_stream, [IO.Compression.CompressionLevel]::Optimal)
                try { $source_stream.CopyTo($gzip) }
                finally { $gzip.Dispose(); $target_stream.Dispose(); $source_stream.Dispose() }
                Remove-Item $file
            }
        }
        finally { $zip.Dispose() }
        exit 0
    }
    catch {
        Write-Host "Source failed: $($_.Exception.Message)"
        Remove-Item $archive -ErrorAction SilentlyContinue
    }
}

Write-Error "Could not fetch EasyTier $version."
exit 1
