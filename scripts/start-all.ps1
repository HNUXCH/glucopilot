<#
.SYNOPSIS
    GlucoPilot 糖航 · 一键启动

.DESCRIPTION
    按依赖顺序拉起四个进程，并逐个做健康检查：

        1. 后端 Spring Boot      http://127.0.0.1:8080
        2. AI 服务 FastAPI       http://127.0.0.1:8000
        3. 运营端（静态托管）     http://127.0.0.1:5173
        4. 患者端 H5（静态托管）  http://127.0.0.1:5174

    已经启动的组件会自动跳过（可重复执行）。

.PARAMETER Rebuild
    强制重新构建后端 jar（mvn package）。

.PARAMETER ResetDb
    启动前清空 H2 数据库，下次启动会重新灌入演示数据（约 2 秒）。

.PARAMETER Dev
    前端改用 vite dev server（需要 pnpm；受限环境里 esbuild 可能起不来，默认用已构建的 dist）。

.PARAMETER Open
    启动完成后用 Edge 打开患者端与运营端。

.PARAMETER SkipAi
    只启动后端与前端（AI 功能会自动降级为本地规则回答）。

.PARAMETER AiWorkers
    AI 服务的 uvicorn 进程数，默认 2。每个进程各持一份知识库索引与预测模型（约 200MB），
    单进程吞吐上限约 100 QPS，4 进程实测可到约 290 QPS。内存紧张时设 1。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/start-all.ps1 -Open

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/start-all.ps1 -ResetDb
#>
[CmdletBinding()]
param(
    [switch]$Rebuild,
    [switch]$ResetDb,
    [switch]$Dev,
    [switch]$Open,
    [switch]$SkipAi,
    [int]$AiWorkers = 2
)

$ErrorActionPreference = "Stop"
try { [Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false) } catch { }

# ---------------------------------------------------------------- 路径与常量
$Root      = Split-Path -Parent $PSScriptRoot
$ServerDir = Join-Path $Root "server"
$AiDir     = Join-Path $Root "ai-service"
$AdminDir  = Join-Path $Root "web-admin"
$PatientDir= Join-Path $Root "web-patient"
$BuildDir  = Join-Path $Root ".build"
$LogDir    = Join-Path $BuildDir "logs"
$Jar       = Join-Path $ServerDir "target\glucopilot-server.jar"

New-Item -ItemType Directory -Force -Path $LogDir | Out-Null

$Ports = [ordered]@{ backend = 8080; ai = 8000; admin = 5173; patient = 5174 }
$script:failed = $false

# ---------------------------------------------------------------- 工具函数
function Test-Port([int]$port, [int]$timeoutMs = 250) {
    $client = New-Object System.Net.Sockets.TcpClient
    try {
        $async = $client.BeginConnect("127.0.0.1", $port, $null, $null)
        if (-not $async.AsyncWaitHandle.WaitOne($timeoutMs)) { return $false }
        $client.EndConnect($async)
        return $true
    } catch {
        return $false
    } finally {
        $client.Close()
    }
}

function Wait-HttpOk([string]$url, [int]$seconds, [string]$label) {
    $deadline = (Get-Date).AddSeconds($seconds)
    $dots = 0
    while ((Get-Date) -lt $deadline) {
        try {
            $r = Invoke-WebRequest -Uri $url -UseBasicParsing -TimeoutSec 3
            if ($r.StatusCode -ge 200 -and $r.StatusCode -lt 400) { return $true }
        } catch { }
        Start-Sleep -Milliseconds 700
        $dots++
        if ($dots % 8 -eq 0) { Write-Host "." -NoNewline -ForegroundColor DarkGray }
    }
    return $false
}

function Start-Detached([string]$file, [string]$arguments, [string]$workDir, [string]$logFile, [string]$title) {
    # 目标：**完全隐藏**地拉起服务，且与启动窗口彻底解耦。
    #
    # 为什么不用 `start /min`：会多出 4 个最小化终端窗口，用户不想要。
    # 为什么不用 `start /b`：子进程与启动窗口共享控制台，关掉窗口服务全挂。
    # 为什么不用 UseShellExecute=$false：子进程会继承调用方 stdout 管道，
    #   在 IDE / CI / 管道捕获输出时调用方会一直等到服务退出（表现为“脚本卡住”）。
    #
    # 这里用 WScript.Shell.Run(windowStyle=0, wait=false)：
    #   - 0 = 隐藏窗口，看不到任何终端
    #   - 独立进程 + 独立控制台，关掉启动窗口不影响服务
    #   - 不继承调用方句柄，脚本立刻返回
    $commandLine = "cmd /c cd /d `"$workDir`" && $file $arguments > `"$logFile`" 2>&1"
    try {
        $shell = New-Object -ComObject WScript.Shell
        $shell.Run($commandLine, 0, $false) | Out-Null
        # 注意：不要 return 任何值，否则调用处的 -NoNewline 输出后面会被追加 "True"
        return
    } catch {
        # 极少数环境禁用 COM 时回退到最小化窗口（至少保证能启动）
        Write-Host ""
        Write-Host "    （隐藏启动失败，回退为最小化窗口：$($_.Exception.Message)）" -ForegroundColor DarkYellow
        $psi = New-Object System.Diagnostics.ProcessStartInfo
        $psi.FileName = "cmd.exe"
        $psi.Arguments = "/c start `"$title`" /min $file $arguments > `"$logFile`" 2>&1"
        $psi.WorkingDirectory = $workDir
        $psi.UseShellExecute = $true
        $psi.WindowStyle = [System.Diagnostics.ProcessWindowStyle]::Hidden
        [System.Diagnostics.Process]::Start($psi) | Out-Null
        return
    }
}

function Show-LogTail([string]$logFile, [int]$lines = 25) {
    if (Test-Path $logFile) {
        Write-Host "    最近日志：" -ForegroundColor DarkGray
        Get-Content $logFile -Tail $lines -Encoding UTF8 | ForEach-Object { Write-Host "      $_" -ForegroundColor DarkGray }
    }
}

function Step([int]$index, [int]$total, [string]$name, [string]$addr) {
    Write-Host ""
    Write-Host ("[{0}/{1}] {2}  " -f $index, $total, $name) -NoNewline -ForegroundColor Cyan
    Write-Host $addr -ForegroundColor DarkGray
}

# ---------------------------------------------------------------- 前置检查
Write-Host ""
Write-Host "  ╔══════════════════════════════════════════════════╗" -ForegroundColor DarkCyan
Write-Host "  ║   GlucoPilot 糖航 · 一键启动                     ║" -ForegroundColor DarkCyan
Write-Host "  ╚══════════════════════════════════════════════════╝" -ForegroundColor DarkCyan

$javaCmd = Get-Command java -ErrorAction SilentlyContinue
if (-not $javaCmd) {
    Write-Host "  ✗ 未找到 java，请先安装 JDK 17+ 并加入 PATH" -ForegroundColor Red
    exit 1
}
$nodeCmd = Get-Command node -ErrorAction SilentlyContinue
if (-not $nodeCmd) {
    Write-Host "  ✗ 未找到 node，请先安装 Node.js 18+ 并加入 PATH" -ForegroundColor Red
    exit 1
}

# ---------------------------------------------------------------- 1. 后端
Step 1 4 "后端 Spring Boot" "http://127.0.0.1:8080  文档 /swagger-ui.html"

if (Test-Port $Ports.backend) {
    Write-Host "    已在运行，跳过" -ForegroundColor DarkYellow
} else {
    if ($ResetDb) {
        $dataDir = Join-Path $ServerDir "data"
        if (Test-Path $dataDir) {
            Remove-Item -Recurse -Force $dataDir -ErrorAction SilentlyContinue
            Write-Host "    已清空数据库，将重新生成演示数据" -ForegroundColor DarkYellow
        }
    }

    if ($Rebuild -or -not (Test-Path $Jar)) {
        Write-Host "    正在构建后端（首次约 1~2 分钟）……" -ForegroundColor Yellow
        Push-Location $ServerDir
        try {
            $mvnArgs = @("-B", "-q", "-DskipTests", "package")
            if (Test-Path (Join-Path $Root "maven-settings.xml")) {
                $mvnArgs = @("-s", "..\maven-settings.xml") + $mvnArgs
            }
            & mvn @mvnArgs
            if ($LASTEXITCODE -ne 0) { throw "mvn package 失败（退出码 $LASTEXITCODE）" }
        } catch {
            Write-Host "    ✗ 后端构建失败：$($_.Exception.Message)" -ForegroundColor Red
            Write-Host "      提示：可先手动执行 cd server && mvn -DskipTests package" -ForegroundColor DarkGray
            exit 1
        } finally {
            Pop-Location
        }
    }

    $env:JAVA_TOOL_OPTIONS = "-Dfile.encoding=UTF-8"
    $log = Join-Path $LogDir "backend.log"
    Write-Host "    正在启动……" -NoNewline
    Start-Detached "java" '-jar "target\glucopilot-server.jar"' $ServerDir $log "GlucoPilot-Backend"

    if (Wait-HttpOk "http://127.0.0.1:8080/actuator/health" 90 "backend") {
        Write-Host " OK" -ForegroundColor Green
    } else {
        Write-Host " 失败" -ForegroundColor Red
        $script:failed = $true
        Show-LogTail $log
    }
}

# ---------------------------------------------------------------- 2. AI 服务
Step 2 4 "AI 服务 FastAPI" "http://127.0.0.1:8000  文档 /docs"

if ($SkipAi) {
    Write-Host "    已按 -SkipAi 跳过（AI 对话会走本地规则降级）" -ForegroundColor DarkYellow
} elseif (Test-Port $Ports.ai) {
    Write-Host "    已在运行，跳过" -ForegroundColor DarkYellow
} else {
    $venvPython = Join-Path $AiDir ".venv\Scripts\python.exe"
    $python = if (Test-Path $venvPython) { $venvPython } else { "python" }

    if (-not (Test-Path $venvPython)) {
        Write-Host "    未检测到 .venv，将使用系统 python" -ForegroundColor DarkYellow
        $hasFastapi = & $python -c "import fastapi, uvicorn; print('ok')" 2>$null
        if ($hasFastapi -ne "ok") {
            Write-Host "    ✗ 缺少依赖。请先执行：" -ForegroundColor Red
            Write-Host "      cd ai-service" -ForegroundColor DarkGray
            Write-Host "      python -m venv .venv" -ForegroundColor DarkGray
            Write-Host "      .venv\Scripts\pip install -r requirements.txt" -ForegroundColor DarkGray
            $script:failed = $true
        }
    }

    if (-not $script:failed) {
        $env:PYTHONIOENCODING = "utf-8"
        $log = Join-Path $LogDir "ai.log"
        $workers = [Math]::Max(1, $AiWorkers)

        # uvicorn 的多 worker 依赖 multiprocessing 管道；受限环境（子进程被禁止建命名管道）
        # 下会直接启动失败。先探测一次，不可用就回退单进程，避免整条一键启动被拖垮。
        # 走 cmd 执行是为了只拿退出码，不让 Python 的 traceback 触发 PowerShell 的错误处理。
        if ($workers -gt 1) {
            $probeOut = & cmd /c "`"$python`" -c `"import multiprocessing as m; m.Pipe(); print('ok')`" 2>nul"
            if ($LASTEXITCODE -ne 0 -or "$probeOut" -notmatch "ok") {
                Write-Host "    当前环境不支持多进程，回退为单进程" -ForegroundColor DarkYellow
                $workers = 1
            }
        }

        if ($workers -gt 1) {
            Write-Host "    正在启动（$workers 个 worker，首次会训练血糖预测模型，约 10~20 秒）……" -NoNewline
        } else {
            Write-Host "    正在启动（首次会训练血糖预测模型，约 10~20 秒）……" -NoNewline
        }
        # 多 worker：每个进程各持一份知识库索引与预测模型，内存约 200MB/进程。
        # 单进程实测吞吐上限约 100 QPS（CPU 密集，GIL 限制），4 进程可到约 290 QPS。
        Start-Detached "`"$python`"" "-m uvicorn app.main:app --host 127.0.0.1 --port 8000 --workers $workers" $AiDir $log "GlucoPilot-AI"

        if (Wait-HttpOk "http://127.0.0.1:8000/health" 150 "ai") {
            try {
                $h = Invoke-RestMethod "http://127.0.0.1:8000/health" -TimeoutSec 5
                Write-Host " OK （provider=$($h.provider), 知识库 $($h.kb_chunks) 块）" -ForegroundColor Green
                if ($h.provider -eq "mock") {
                    Write-Host "      提示：当前为 mock 模式（离线可用）。要接真实大模型，在 ai-service/.env 里配置" -ForegroundColor DarkGray
                    Write-Host "            LLM_PROVIDER=deepseek  且  DEEPSEEK_API_KEY=sk-xxx" -ForegroundColor DarkGray
                }
            } catch {
                Write-Host " OK" -ForegroundColor Green
            }
        } else {
            Write-Host " 失败" -ForegroundColor Red
            $script:failed = $true
            Show-LogTail $log
        }
    }
}

# ---------------------------------------------------------------- 3 & 4. 前端
function Start-Frontend([string]$name, [string]$dir, [int]$port) {
    if (Test-Port $port) {
        Write-Host "    已在运行，跳过" -ForegroundColor DarkYellow
        return $true
    }

    $distIndex = Join-Path $dir "dist\index.html"
    $log = Join-Path $LogDir "$name.log"

    if ($Dev) {
        $pnpm = Get-Command pnpm -ErrorAction SilentlyContinue
        if (-not $pnpm) {
            Write-Host "    ✗ -Dev 模式需要 pnpm，但未安装" -ForegroundColor Red
            return $false
        }
        Write-Host "    以 vite dev 启动……" -NoNewline
        Start-Detached "cmd" "/c pnpm dev" $dir $log "GlucoPilot-$name"
        $ok = Wait-HttpOk "http://127.0.0.1:$port/" 90 $name
    } else {
        if (-not (Test-Path $distIndex)) {
            Write-Host "    未找到 dist，尝试构建……" -ForegroundColor Yellow
            Push-Location $dir
            try {
                & pnpm install
                & pnpm build
                if ($LASTEXITCODE -ne 0) { throw "pnpm build 失败" }
            } catch {
                Write-Host "    ✗ 前端构建失败：$($_.Exception.Message)" -ForegroundColor Red
                Write-Host "      可改用 -Dev 让脚本以 vite dev 启动，或手动 cd $name && pnpm install && pnpm build" -ForegroundColor DarkGray
                return $false
            } finally {
                Pop-Location
            }
        }
        Write-Host "    托管 dist 静态产物……" -NoNewline
        # 注意：ROOT 必须是 <项目>/dist，不是 <项目> 本身。
        # 传错会命中 SPA 回退，把开发版 index.html（引用 /src/main.ts）当成 200 返回，页面直接白屏。
        $serveRoot = Join-Path $dir "dist"
        if (-not (Test-Path (Join-Path $serveRoot "index.html"))) {
            Write-Host " 失败" -ForegroundColor Red
            Write-Host "    ✗ $serveRoot\index.html 不存在，请先构建前端" -ForegroundColor Red
            return $false
        }
        Start-Detached "node" "scripts\serve-dist.mjs --root `"$($serveRoot -replace '\\', '/')`" --port $port --proxy http://127.0.0.1:8080" $Root $log "GlucoPilot-$name"
        $ok = Wait-HttpOk "http://127.0.0.1:$port/" 40 $name
        if ($ok) {
            # 健康检查再确认一次：页面必须是构建产物（引用 /assets/），而不是开发入口
            try {
                $html = (Invoke-WebRequest "http://127.0.0.1:$port/" -UseBasicParsing -TimeoutSec 5).Content
                if ($html -match '/src/main\.ts') {
                    Write-Host " 异常" -ForegroundColor Red
                    Write-Host "    ✗ 返回的是开发版 index.html（引用了 /src/main.ts），静态目录配置有误" -ForegroundColor Red
                    Show-LogTail $log
                    return $false
                }
            } catch { }
        }
    }

    if ($ok) {
        Write-Host " OK" -ForegroundColor Green
        return $true
    }
    Write-Host " 失败" -ForegroundColor Red
    Show-LogTail $log
    return $false
}

Step 3 4 "运营端" "http://127.0.0.1:5173"
if (-not (Start-Frontend "admin" $AdminDir $Ports.admin)) { $script:failed = $true }

Step 4 4 "患者端 H5" "http://127.0.0.1:5174"
if (-not (Start-Frontend "patient" $PatientDir $Ports.patient)) { $script:failed = $true }

# ---------------------------------------------------------------- 打开浏览器
function Open-Url([string]$url) {
    # 用 UseShellExecute 的 Process.Start，而不是 Start-Process：
    # 后者会复制父进程环境变量，本机同时存在 NO_PROXY / no_proxy 时会抛「已添加了具有相同键的项」。
    try {
        $psi = New-Object System.Diagnostics.ProcessStartInfo
        $psi.FileName = $url
        $psi.UseShellExecute = $true
        [System.Diagnostics.Process]::Start($psi) | Out-Null
        return $true
    } catch {
        try {
            & cmd /c start "" "$url" | Out-Null
            return $true
        } catch {
            return $false
        }
    }
}

if ($Open -and -not $script:failed) {
    $edge = @(
        "C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe",
        "C:\Program Files\Microsoft\Edge\Application\msedge.exe"
    ) | Where-Object { Test-Path $_ } | Select-Object -First 1

    $opened = $false
    try {
        if ($edge) {
            $psi = New-Object System.Diagnostics.ProcessStartInfo
            $psi.FileName = $edge
            $psi.Arguments = "--new-window http://127.0.0.1:5174/"
            $psi.UseShellExecute = $true
            [System.Diagnostics.Process]::Start($psi) | Out-Null

            $psi2 = New-Object System.Diagnostics.ProcessStartInfo
            $psi2.FileName = $edge
            $psi2.Arguments = "--new-window http://127.0.0.1:5173/"
            $psi2.UseShellExecute = $true
            [System.Diagnostics.Process]::Start($psi2) | Out-Null
            $opened = $true
        } else {
            $opened = (Open-Url "http://127.0.0.1:5174/") -and (Open-Url "http://127.0.0.1:5173/")
        }
    } catch {
        # 浏览器打不开不影响服务本身，仅提示手动访问
        $opened = $false
    }

    if ($opened) {
        Write-Host ""
        Write-Host "    已用 Edge 打开患者端与运营端" -ForegroundColor DarkCyan
    } else {
        Write-Host ""
        Write-Host "    （自动打开浏览器失败，请手动访问上面的地址）" -ForegroundColor DarkYellow
    }
}

# ---------------------------------------------------------------- 汇总
Write-Host ""
if ($script:failed) {
    Write-Host "  ⚠ 有组件启动失败，请查看上面的日志。" -ForegroundColor Red
    Write-Host "    日志目录：$LogDir" -ForegroundColor DarkGray
    exit 1
}

Write-Host "  ══════════════════════════════════════════════════" -ForegroundColor DarkCyan
Write-Host "   全部就绪（服务已在后台隐藏运行）" -ForegroundColor Green
Write-Host "  ══════════════════════════════════════════════════" -ForegroundColor DarkCyan
Write-Host ""
Write-Host "   患者端 H5     http://127.0.0.1:5174" -ForegroundColor White
Write-Host "   运营端        http://127.0.0.1:5173" -ForegroundColor White
Write-Host "   接口文档      http://127.0.0.1:8080/swagger-ui.html" -ForegroundColor White
Write-Host "   AI 服务文档   http://127.0.0.1:8000/docs" -ForegroundColor White
Write-Host ""
Write-Host "   运营账号      admin / admin123      （还有 operator/operator123、auditor/auditor123）" -ForegroundColor DarkGray
Write-Host "   患者账号      demo-patient-1        （登录页点「直接使用体验账号」即可）" -ForegroundColor DarkGray
Write-Host ""
Write-Host "   四个服务进程（后端 / AI / 两个前端托管）都在后台隐藏运行，" -ForegroundColor DarkGray
Write-Host "   不会占用任务栏，也不会弹出终端窗口；关闭本窗口不影响它们。" -ForegroundColor DarkGray
Write-Host ""
Write-Host "   停止服务      powershell -ExecutionPolicy Bypass -File scripts/stop-all.ps1" -ForegroundColor DarkGray
Write-Host "   查看日志      $LogDir" -ForegroundColor DarkGray
Write-Host ""
