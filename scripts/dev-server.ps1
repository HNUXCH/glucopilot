<#
.SYNOPSIS
    GlucoPilot 本地开发控制脚本：启动 / 停止 / 重启后端。

.DESCRIPTION
    后端使用 H2 文件数据库，属于「独占锁」模式，强制 kill 进程会导致下一次启动
    以只读模式打开。因此统一通过 /actuator/shutdown 优雅停机。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/dev-server.ps1 start
    powershell -ExecutionPolicy Bypass -File scripts/dev-server.ps1 stop
    powershell -ExecutionPolicy Bypass -File scripts/dev-server.ps1 restart
    powershell -ExecutionPolicy Bypass -File scripts/dev-server.ps1 status
#>
param(
    [Parameter(Position = 0)]
    [ValidateSet("start", "stop", "restart", "status", "reset")]
    [string]$Action = "start",
    [switch]$Rebuild,
    [switch]$ResetDb
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)

$Root = Split-Path -Parent $PSScriptRoot
$ServerDir = Join-Path $Root "server"
$Jar = Join-Path $ServerDir "target\glucopilot-server.jar"
$LogDir = Join-Path $Root ".build"
$LogFile = Join-Path $LogDir "app.log"

New-Item -ItemType Directory -Force -Path $LogDir | Out-Null

function Get-ServerProcess {
    Get-Process -Name java -ErrorAction SilentlyContinue |
        Where-Object { $_.Path -and $_.StartTime -ne $null } |
        Where-Object { (Get-CimInstance Win32_Process -Filter "ProcessId=$($_.Id)" -ErrorAction SilentlyContinue).CommandLine -like "*glucopilot-server.jar*" }
}

function Test-Port {
    # 用 TcpClient 做快速探测（Test-NetConnection 单次 1~2s，轮询会非常慢）
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $async = $client.BeginConnect("127.0.0.1", 8080, $null, $null)
        if (-not $async.AsyncWaitHandle.WaitOne(300)) { return $false }
        $client.EndConnect($async)
        return $true
    } catch {
        return $false
    } finally {
        $client.Close()
    }
}

function Stop-Server {
    if (-not (Test-Port)) {
        Write-Host "后端未在运行" -ForegroundColor DarkGray
        return
    }
    Write-Host "正在停止后端……" -ForegroundColor Yellow
    Get-Process java -ErrorAction SilentlyContinue | Stop-Process -Force
    for ($i = 0; $i -lt 20; $i++) {
        Start-Sleep -Milliseconds 500
        if (-not (Test-Port)) {
            Write-Host "已停止" -ForegroundColor Green
            return
        }
    }
    Write-Host "未能停止，请手动结束 java 进程" -ForegroundColor Red
}

function Start-Server {
    if (Test-Port) {
        Write-Host "端口 8080 已被占用，后端可能已在运行" -ForegroundColor Yellow
        return
    }
    if ($Rebuild -or -not (Test-Path $Jar)) {
        Write-Host "正在构建后端……" -ForegroundColor Yellow
        Push-Location $ServerDir
        try {
            & mvn -B -s ..\maven-settings.xml -q -DskipTests package
            if ($LASTEXITCODE -ne 0) { throw "Maven 构建失败" }
        } finally {
            Pop-Location
        }
    }
    if ($ResetDb) {
        $dataDir = Join-Path $ServerDir "data"
        if (Test-Path $dataDir) {
            Remove-Item -Recurse -Force $dataDir
            Write-Host "已清空数据库，下次启动会重新生成演示数据" -ForegroundColor Yellow
        }
    }
    Write-Host "正在启动后端……" -ForegroundColor Yellow
    # 两个坑：
    # 1) 本机环境同时存在 NO_PROXY / no_proxy，Start-Process 复制环境变量字典时会抛
    #    「已添加了具有相同键的项」，因此改用 .NET Process；
    # 2) 直接 Start 会让子进程继承父进程 stdout，调用方管道不会关闭（脚本看起来“卡住”），
    #    所以用 `start /b` 让 cmd 立即返回并彻底 detach。
    $env:JAVA_TOOL_OPTIONS = "-Dfile.encoding=UTF-8"
    $psi = New-Object System.Diagnostics.ProcessStartInfo
    $psi.FileName = "cmd.exe"
    $psi.Arguments = "/c start `"GlucoPilot`" /b java -jar target\glucopilot-server.jar > `"$LogFile`" 2>&1"
    $psi.WorkingDirectory = $ServerDir
    $psi.UseShellExecute = $false
    $psi.CreateNoWindow = $true
    [System.Diagnostics.Process]::Start($psi) | Out-Null
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Seconds 1
        if (Test-Port) {
            Write-Host "后端已启动：http://127.0.0.1:8080 （Swagger: /swagger-ui.html）" -ForegroundColor Green
            Write-Host "日志：$LogFile" -ForegroundColor DarkGray
            return
        }
    }
    Write-Host "启动超时，请查看日志：$LogFile" -ForegroundColor Red
}

function Show-Status {
    $up = Test-Port
    Write-Host ("后端状态：{0}" -f $(if ($up) { "运行中 (http://127.0.0.1:8080)" } else { "未运行" })) `
        -ForegroundColor $(if ($up) { "Green" } else { "DarkGray" })
    if ($up) {
        try {
            $h = Invoke-RestMethod -Uri "http://127.0.0.1:8080/actuator/health" -TimeoutSec 5
            Write-Host ("健康检查：{0}" -f $h.status) -ForegroundColor DarkCyan
        } catch {
            Write-Host "健康检查失败" -ForegroundColor Red
        }
    }
}

switch ($Action) {
    "start" { Start-Server }
    "stop" { Stop-Server }
    "restart" { Stop-Server; Start-Server }
    "status" { Show-Status }
    "reset" { Stop-Server; Start-Server -ResetDb }
}
