<#
.SYNOPSIS
    GlucoPilot 后端全链路冒烟测试。

.DESCRIPTION
    依次验证运营端与患者端的核心接口，以及 AI 对话的 SSE 流式链路。
    输出每个用例的状态码、耗时与关键字段摘要，最后统计通过率。

.EXAMPLE
    pwsh -File scripts/smoke.ps1
    pwsh -File scripts/smoke.ps1 -BaseUrl http://127.0.0.1:8080
#>
param(
    [string]$BaseUrl = "http://127.0.0.1:8080",
    [string]$AdminUser = "admin",
    [string]$AdminPass = "admin123",
    [string]$PatientOpenId = "demo-patient-1",
    [switch]$SkipAi
)

$ErrorActionPreference = "Stop"
[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false)
$script:pass = 0
$script:fail = 0
$script:failures = @()

function Invoke-Api {
    param(
        [string]$Name,
        [string]$Method = "GET",
        [string]$Path,
        $Body = $null,
        [string]$Token,
        [int]$ExpectCode = 0
    )
    $headers = @{}
    if ($Token) { $headers["Authorization"] = "Bearer $Token" }
    if ($null -ne $Body) { $headers["Content-Type"] = "application/json" }
    $url = "$BaseUrl/api/v1$Path"
    $sw = [Diagnostics.Stopwatch]::StartNew()
    try {
        $params = @{ Uri = $url; Method = $Method; Headers = $headers; TimeoutSec = 30 }
        if ($null -ne $Body) {
            # 关键：PowerShell 默认按 ANSI(GBK) 编码发送中文，库里会存成 "??" 乱码。
            # 必须显式转成 UTF-8 字节数组并声明 charset。
            $headers["Content-Type"] = "application/json; charset=utf-8"
            $json = $Body | ConvertTo-Json -Compress -Depth 8
            $params["Body"] = [System.Text.Encoding]::UTF8.GetBytes($json)
        }
        $resp = Invoke-RestMethod @params
        $sw.Stop()
        $code = if ($null -ne $resp.code) { $resp.code } else { -1 }
        if ($code -eq $ExpectCode) {
            $script:pass++
            Write-Host ("  [PASS] {0,-46} {1,4}ms  code={2}" -f $Name, $sw.ElapsedMilliseconds, $code) -ForegroundColor DarkGray
            return $resp.data
        }
        $script:fail++
        $script:failures += "$Name -> code=$code msg=$($resp.message)"
        Write-Host ("  [FAIL] {0,-46} {1,4}ms  code={2} msg={3}" -f $Name, $sw.ElapsedMilliseconds, $code, $resp.message) -ForegroundColor Red
        return $null
    } catch {
        $sw.Stop()
        $script:fail++
        $script:failures += "$Name -> $($_.Exception.Message)"
        Write-Host ("  [FAIL] {0,-46} {1,4}ms  {2}" -f $Name, $sw.ElapsedMilliseconds, $_.Exception.Message) -ForegroundColor Red
        return $null
    }
}

function Write-Section($title) {
    Write-Host ""
    Write-Host "== $title ==" -ForegroundColor Cyan
}

# ------------------------------------------------------------------ 运营端
Write-Section "运营端登录与看板"

$adminLogin = Invoke-Api -Name "运营端登录" -Method POST -Path "/auth/admin/login" `
    -Body @{ username = $AdminUser; password = $AdminPass }
$adminToken = $adminLogin.token
if (-not $adminToken) { Write-Host "管理员登录失败，终止" -ForegroundColor Red; exit 1 }

Invoke-Api -Name "当前用户信息" -Path "/auth/me" -Token $adminToken | Out-Null

$overview = Invoke-Api -Name "看板概览" -Path "/admin/dashboard/overview" -Token $adminToken
Write-Host ("         患者 {0} / 设备 {1} / 今日记录 {2} / 平均 TIR {3:P1}" -f `
        $overview.patientTotal, $overview.deviceTotal, $overview.readingToday, $overview.tirAvg) -ForegroundColor DarkCyan

Invoke-Api -Name "看板趋势(30d)" -Path "/admin/dashboard/trend?days=30" -Token $adminToken | Out-Null
Invoke-Api -Name "血糖分布" -Path "/admin/dashboard/glucose-distribution?days=7" -Token $adminToken | Out-Null
Invoke-Api -Name "设备状态分布" -Path "/admin/dashboard/device-status" -Token $adminToken | Out-Null
Invoke-Api -Name "异常患者 TOP5" -Path "/admin/dashboard/top-abnormal-patients?limit=5" -Token $adminToken | Out-Null

Write-Section "运营端业务管理"

$patients = Invoke-Api -Name "患者列表" -Path "/admin/patients?page=1&size=5" -Token $adminToken
$pid1 = $patients.records[0].id
Invoke-Api -Name "患者详情" -Path "/admin/patients/$pid1" -Token $adminToken | Out-Null

$devices = Invoke-Api -Name "设备列表" -Path "/admin/devices?page=1&size=5" -Token $adminToken
Write-Host ("         设备总数 {0}，首条 SN={1} 状态={2}" -f $devices.total, $devices.records[0].sn, $devices.records[0].status) -ForegroundColor DarkCyan

Invoke-Api -Name "待审核帖子" -Path "/admin/posts?status=PENDING&page=1&size=5" -Token $adminToken | Out-Null
$posts = Invoke-Api -Name "帖子列表" -Path "/admin/posts?page=1&size=3" -Token $adminToken
if ($posts.records.Count -gt 0) {
    Invoke-Api -Name "审核通过帖子" -Method POST -Path "/admin/posts/$($posts.records[0].id)/audit" `
        -Body @{ action = "APPROVE"; reason = "冒烟测试自动通过" } -Token $adminToken | Out-Null
}

Invoke-Api -Name "商城商品" -Path "/admin/mall/items" -Token $adminToken | Out-Null
Invoke-Api -Name "兑换订单" -Path "/admin/mall/orders?page=1&size=5" -Token $adminToken | Out-Null
Invoke-Api -Name "审计日志" -Path "/admin/audit-logs?page=1&size=5" -Token $adminToken | Out-Null
Invoke-Api -Name "系统配置" -Path "/admin/config" -Token $adminToken | Out-Null

Write-Section "运营端 AI 管理"

$aiStats = Invoke-Api -Name "AI 统计" -Path "/admin/ai/stats?days=7" -Token $adminToken
Write-Host ("         对话 {0} 次，平均延迟 {1}ms，平均首字 {2}ms" -f `
        $aiStats.totalChats, $aiStats.avgLatencyMs, $aiStats.avgFirstTokenMs) -ForegroundColor DarkCyan
Invoke-Api -Name "AI 运行状态" -Path "/admin/ai/runtime" -Token $adminToken | Out-Null
$conv = Invoke-Api -Name "AI 会话列表" -Path "/admin/ai/conversations?page=1&size=5" -Token $adminToken
if ($conv.records.Count -gt 0) {
    Invoke-Api -Name "AI 会话详情(审计)" -Path "/admin/ai/conversations/$($conv.records[0].sessionId)/messages" -Token $adminToken | Out-Null
}
Invoke-Api -Name "知识库检索" -Method POST -Path "/admin/ai/kb/search" `
    -Body @{ query = "低血糖怎么处理"; top_k = 3 } -Token $adminToken | Out-Null

# ------------------------------------------------------------------ 患者端
Write-Section "患者端"

$patientLogin = Invoke-Api -Name "患者登录" -Method POST -Path "/auth/patient/login" `
    -Body @{ openId = $PatientOpenId }
$patientToken = $patientLogin.token
$patientId = $patientLogin.patient.id
Write-Host ("         患者 {0}（ID={1}）积分 {2}" -f $patientLogin.patient.nickname, $patientId, $patientLogin.patient.pointsBalance) -ForegroundColor DarkCyan

$profile = Invoke-Api -Name "个人档案" -Path "/patient/profile" -Token $patientToken
Invoke-Api -Name "更新档案" -Method PUT -Path "/patient/profile" `
    -Body @{ heightCm = 169.5; weightKg = 61.5; city = "杭州" } -Token $patientToken | Out-Null

$dev = Invoke-Api -Name "我的设备" -Path "/patient/device" -Token $patientToken
Write-Host ("         绑定状态={0} SN={1}" -f $dev.bound, $dev.device.sn) -ForegroundColor DarkCyan

$latest = Invoke-Api -Name "最新血糖" -Path "/glucose/latest" -Token $patientToken
Write-Host ("         最新读数 {0} mmol/L（{1}）" -f $latest.value, $latest.period) -ForegroundColor DarkCyan

$summary = Invoke-Api -Name "血糖指标 7 天" -Path "/glucose/summary?days=7" -Token $patientToken
Write-Host ("         TIR {0:P1} / 平均 {1} / CV {2} / GMI {3} / 评分 {4}({5})" -f `
        $summary.tir, $summary.avg, $summary.cv, $summary.gmi, $summary.score, $summary.scoreLevel) -ForegroundColor DarkCyan

Invoke-Api -Name "血糖指标 30 天" -Path "/glucose/summary?days=30" -Token $patientToken | Out-Null
Invoke-Api -Name "血糖趋势 30 天" -Path "/glucose/trend?days=30" -Token $patientToken | Out-Null
Invoke-Api -Name "24 小时分布" -Path "/glucose/hourly-distribution?days=30" -Token $patientToken | Out-Null
Invoke-Api -Name "时段分布" -Path "/glucose/period-distribution?days=30" -Token $patientToken | Out-Null
$report = Invoke-Api -Name "健康周报" -Path "/glucose/report?type=WEEK" -Token $patientToken
Write-Host ("         建议 {0} 条，风险 {1} 条" -f $report.suggestions.Count, $report.risks.Count) -ForegroundColor DarkCyan

$created = Invoke-Api -Name "新增血糖记录" -Method POST -Path "/glucose/readings" `
    -Body @{ value = 6.4; period = "FASTING"; note = "冒烟测试" } -Token $patientToken
Invoke-Api -Name "血糖记录列表" -Path "/glucose/readings?page=1&size=5" -Token $patientToken | Out-Null
if ($created.id) {
    Invoke-Api -Name "删除血糖记录" -Method DELETE -Path "/glucose/readings/$($created.id)" -Token $patientToken | Out-Null
}

Write-Section "患者端社区与积分"

$feed = Invoke-Api -Name "社区帖子流" -Path "/community/posts?page=1&size=5&sort=hot" -Token $patientToken
Write-Host ("         帖子 {0} 篇，首篇「{1}」" -f $feed.total, $feed.records[0].title) -ForegroundColor DarkCyan
Invoke-Api -Name "帖子详情" -Path "/community/posts/$($feed.records[0].id)" -Token $patientToken | Out-Null
Invoke-Api -Name "点赞帖子" -Method POST -Path "/community/posts/$($feed.records[0].id)/like" -Token $patientToken | Out-Null
Invoke-Api -Name "评论列表" -Path "/community/posts/$($feed.records[0].id)/comments?page=1&size=5" -Token $patientToken | Out-Null
Invoke-Api -Name "发表评论" -Method POST -Path "/community/posts/$($feed.records[0].id)/comments" `
    -Body @{ content = "冒烟测试评论，很有帮助！"; parentId = 0 } -Token $patientToken | Out-Null
Invoke-Api -Name "话题列表" -Path "/community/topics" -Token $patientToken | Out-Null

$newPost = Invoke-Api -Name "发布帖子(AI 审核)" -Method POST -Path "/community/posts" `
    -Body @{ title = "冒烟测试：记录一下今天的空腹血糖"; content = "今天空腹 6.1，继续保持，大家加油。"; topic = "经验分享" } `
    -Token $patientToken
Write-Host ("         审核结果 status={0} score={1}" -f $newPost.status, $newPost.auditScore) -ForegroundColor DarkCyan

$points = Invoke-Api -Name "我的积分" -Path "/reward/points?page=1&size=5" -Token $patientToken
Write-Host ("         积分余额 {0}" -f $points.balance) -ForegroundColor DarkCyan
$mall = Invoke-Api -Name "积分商城" -Path "/reward/mall" -Token $patientToken
Invoke-Api -Name "兑换订单列表" -Path "/reward/orders?page=1&size=5" -Token $patientToken | Out-Null

Write-Section "患者端提醒与预警"

Invoke-Api -Name "提醒列表" -Path "/reminders" -Token $patientToken | Out-Null
$rm = Invoke-Api -Name "新增提醒" -Method POST -Path "/reminders" `
    -Body @{ label = "冒烟-睡前血糖"; remindTime = "22:30"; weekdays = "1,3,5" } -Token $patientToken
if ($rm.id) {
    Invoke-Api -Name "更新提醒" -Method PUT -Path "/reminders/$($rm.id)" `
        -Body @{ label = "冒烟-睡前血糖"; remindTime = "22:45"; weekdays = "1,3,5"; enabled = $false } -Token $patientToken | Out-Null
    Invoke-Api -Name "删除提醒" -Method DELETE -Path "/reminders/$($rm.id)" -Token $patientToken | Out-Null
}

$alerts = Invoke-Api -Name "健康预警" -Path "/alerts?page=1&size=5" -Token $patientToken
if ($alerts.records.Count -gt 0) {
    Invoke-Api -Name "标记预警已读" -Method POST -Path "/alerts/$($alerts.records[0].id)/read" -Token $patientToken | Out-Null
}

# ------------------------------------------------------------------ AI 流式
if (-not $SkipAi) {
    Write-Section "AI 对话 (SSE 流式)"

    $body = @{
        message     = "我最近空腹血糖 7.8，早餐应该怎么吃？"
        clientMsgId = [guid]::NewGuid().ToString()
    } | ConvertTo-Json -Compress

    # 注意：Windows 下 curl -d 传中文会被按 ANSI 编码，必须写 UTF-8 文件再 --data-binary
    $bodyFile = Join-Path ([System.IO.Path]::GetTempPath()) ("gp-ai-" + [guid]::NewGuid().ToString("N") + ".json")
    [System.IO.File]::WriteAllText($bodyFile, $body, (New-Object System.Text.UTF8Encoding($false)))

    $tmp = [System.IO.Path]::GetTempFileName()
    $sw = [Diagnostics.Stopwatch]::StartNew()
    & curl.exe -s -N --max-time 90 -X POST "$BaseUrl/api/v1/ai/chat" `
        -H "Content-Type: application/json" `
        -H "Authorization: Bearer $patientToken" `
        --data-binary "@$bodyFile" 2>&1 | Set-Content -Path $tmp -Encoding UTF8
    $sw.Stop()
    Remove-Item $bodyFile -Force -ErrorAction SilentlyContinue

    $raw = Get-Content $tmp -Raw -Encoding UTF8
    Remove-Item $tmp -Force -ErrorAction SilentlyContinue
    $counts = @{}
    foreach ($line in ($raw -split "`n")) {
        if ($line -match '^event:\s*(\w+)') {
            $name = $Matches[1]
            if ($counts.ContainsKey($name)) { $counts[$name]++ } else { $counts[$name] = 1 }
        }
    }
    $deltaCount = if ($counts.ContainsKey('delta')) { $counts['delta'] } else { 0 }
    if ($deltaCount -gt 0 -and $counts.ContainsKey('done')) {
        $script:pass++
        Write-Host ("  [PASS] {0,-46} {1,4}ms  delta={2} tool={3} citation={4}" -f `
                "AI 流式对话", $sw.ElapsedMilliseconds, $deltaCount,
            $(if ($counts.ContainsKey('tool')) { $counts['tool'] } else { 0 }),
            $(if ($counts.ContainsKey('citation')) { $counts['citation'] } else { 0 })) -ForegroundColor DarkGray
        $doneLine = ($raw -split "`n") | Where-Object { $_ -match '"latencyMs"' } | Select-Object -Last 1
        Write-Host ("         done: {0}" -f $doneLine.Trim()) -ForegroundColor DarkCyan
    } else {
        $script:fail++
        $script:failures += "AI 流式对话 -> 未收到完整事件流"
        Write-Host "  [FAIL] AI 流式对话" -ForegroundColor Red
        Write-Host ($raw.Substring(0, [Math]::Min(600, $raw.Length))) -ForegroundColor DarkYellow
    }

    Invoke-Api -Name "AI 会话列表(患者)" -Path "/ai/conversations?page=1&size=5" -Token $patientToken | Out-Null
}

# ------------------------------------------------------------------ 汇总
Write-Host ""
Write-Host ("====== 结果：通过 {0}，失败 {1} ======" -f $script:pass, $script:fail) -ForegroundColor $(if ($script:fail -eq 0) { "Green" } else { "Yellow" })
if ($script:failures.Count -gt 0) {
    Write-Host "失败明细：" -ForegroundColor Red
    $script:failures | ForEach-Object { Write-Host "  - $_" -ForegroundColor Red }
    exit 1
}
exit 0
