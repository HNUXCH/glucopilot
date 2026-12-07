<#
.SYNOPSIS
    GlucoPilot 糖航 · 一键停止

.DESCRIPTION
    按端口反查进程并结束，覆盖后端(8080)、AI 服务(8000)、运营端(5173)、患者端(5174)。
    只结束监听这些端口的进程，不会影响你机器上其它的 Java / Node / Python 程序。

.PARAMETER Quiet
    不输出过程信息（供其它脚本调用）。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/stop-all.ps1
#>
[CmdletBinding()]
param([switch]$Quiet)

$ErrorActionPreference = "SilentlyContinue"
try { [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false) } catch { }

function Write-Line([string]$text, [string]$color = "Gray") {
    if (-not $Quiet) { Write-Host $text -ForegroundColor $color }
}

# 通过 netstat 反查监听指定端口的 PID（不依赖管理员权限 / CIM）
function Get-PidsOnPort([int]$port) {
    $result = @()
    $lines = & netstat -ano -p TCP 2>$null
    foreach ($line in $lines) {
        if ($line -match "^\s*TCP\s+\S+:$port\s+\S+\s+LISTENING\s+(\d+)\s*$") {
            $result += [int]$Matches[1]
        }
    }
    return ($result | Select-Object -Unique)
}

function Get-ProcessNameSafe([int]$procId) {
    try { (Get-Process -Id $procId -ErrorAction Stop).ProcessName } catch { "unknown" }
}

$targets = [ordered]@{
    5174 = "患者端 H5"
    5173 = "运营端"
    8000 = "AI 服务"
    8080 = "后端 Spring Boot"
}

if (-not $Quiet) {
    Write-Host ""
    Write-Host "  GlucoPilot 糖航 · 正在停止服务" -ForegroundColor Cyan
    Write-Host ""
}

$stopped = 0
foreach ($port in $targets.Keys) {
    $name = $targets[$port]
    $pids = Get-PidsOnPort $port
    if (-not $pids -or $pids.Count -eq 0) {
        Write-Line ("  :{0,-5} {1,-18} 未运行" -f $port, $name) "DarkGray"
        continue
    }
    foreach ($procId in $pids) {
        # netstat 结果可能已经过期（进程在查询与结束之间自己退出了），先确认还活着
        if (-not (Get-Process -Id $procId -ErrorAction SilentlyContinue)) {
            Write-Line ("  :{0,-5} {1,-18} 已退出" -f $port, $name) "DarkGray"
            continue
        }
        $pname = Get-ProcessNameSafe $procId
        try {
            Stop-Process -Id $procId -Force -ErrorAction Stop
            Write-Line ("  :{0,-5} {1,-18} 已停止（{2}, pid={3}）" -f $port, $name, $pname, $procId) "Green"
            $stopped++
        } catch {
            # 极少数情况下进程恰好在此刻退出，视为已停止
            if (-not (Get-Process -Id $procId -ErrorAction SilentlyContinue)) {
                Write-Line ("  :{0,-5} {1,-18} 已退出" -f $port, $name) "DarkGray"
            } else {
                Write-Line ("  :{0,-5} {1,-18} 停止失败（pid={2}）：{3}" -f $port, $name, $procId, $_.Exception.Message) "Red"
            }
        }
    }
}

# 兜底：结束残留的、由本仓库启动的 node 静态服务（cmd 子进程可能未随端口释放）
$rootPath = Split-Path -Parent $PSScriptRoot
$stray = Get-Process node -ErrorAction SilentlyContinue | Where-Object {
    try {
        $cmdline = (Get-CimInstance Win32_Process -Filter "ProcessId=$($_.Id)" -ErrorAction Stop).CommandLine
        $cmdline -and $cmdline -like "*serve-dist.mjs*"
    } catch { $false }
}
foreach ($p in $stray) {
    Stop-Process -Id $p.Id -Force -ErrorAction SilentlyContinue
    Write-Line ("  额外清理残留静态服务 pid={0}" -f $p.Id) "DarkYellow"
}

if (-not $Quiet) {
    Write-Host ""
    if ($stopped -eq 0) {
        Write-Host "  所有服务本来就没在运行" -ForegroundColor DarkGray
    } else {
        Write-Host ("  完成，共停止 {0} 个进程" -f $stopped) -ForegroundColor Green
    }
    Write-Host ""
}
