# Codex 远程 · 跨局域网远程隧道守护脚本（可选功能，先核验并信任隧道服务的 SSH 主机密钥）
# 通过 Windows 自带的 OpenSSH 连接 Serveo 免费反向隧道，把本机 127.0.0.1:8787 暴露为 HTTPS 地址。
# 隧道地址会变化，所以每次拿到地址后写入 remote-url.txt，pair.html 会读取并生成远程二维码。
$ErrorActionPreference = 'SilentlyContinue'
$base = Split-Path -Parent $MyInvocation.MyCommand.Path
$dataDir = if ($env:CODEX_MOBILE_DATA) { $env:CODEX_MOBILE_DATA } else { $base }
$urlFile = Join-Path $dataDir 'remote-url.txt'
$outLog = Join-Path $base 'remote-tunnel.log'
$errLog = Join-Path $base 'remote-tunnel-err.log'

$sshCandidates = @(
  (Join-Path $env:SystemRoot 'System32\OpenSSH\ssh.exe'),
  (Join-Path $env:ProgramFiles 'Git\usr\bin\ssh.exe'),
  'C:\Program Files\Git\usr\bin\ssh.exe'
)
$ssh = $null
foreach ($c in $sshCandidates) { if (Test-Path $c) { $ssh = $c; break } }
if (-not $ssh) { exit 0 }

$argLine = '-o StrictHostKeyChecking=yes -o BatchMode=yes -o ServerAliveInterval=30 -o ServerAliveCountMax=3 -o ExitOnForwardFailure=yes -o ConnectTimeout=15 -R 80:127.0.0.1:8787 serveo.net'

while ($true) {
  Remove-Item -Force $urlFile -ErrorAction SilentlyContinue
  Remove-Item -Force $outLog, $errLog -ErrorAction SilentlyContinue
  $p = Start-Process -FilePath $ssh -ArgumentList $argLine -RedirectStandardOutput $outLog -RedirectStandardError $errLog -WindowStyle Hidden -PassThru
  $written = $false
  while ($p -and -not $p.HasExited) {
    Start-Sleep -Milliseconds 600
    if (-not $written -and (Test-Path $outLog)) {
      $txt = Get-Content -Raw -Path $outLog -ErrorAction SilentlyContinue
      if ($txt -match 'https://[a-zA-Z0-9.-]+\.serveousercontent\.com') {
        Set-Content -Path $urlFile -Value $matches[0] -NoNewline -Encoding ASCII
        $written = $true
      }
    }
  }
  Remove-Item -Force $urlFile -ErrorAction SilentlyContinue
  Start-Sleep -Seconds 3
}