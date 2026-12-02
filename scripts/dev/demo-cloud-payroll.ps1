# C2 | Phát hành sẵn kỳ lương T-3 và T-2 cho dữ liệu demo qua API thật (PowerShell 5.1).
# Chạy sau demo-cloud.sql và demo-cloud-refresh.sql. KHÔNG đụng T-1: kỳ đó để tính trực tiếp lúc demo.
#   hr.company: mở kỳ → khóa → tính → gửi duyệt; hr.approver: duyệt; hr.company: phát hành.
# Kỳ đã có thì bỏ qua bước đã làm, nên chạy lại an toàn. Lỗi API: in mã lỗi và dừng (exit 1).
#   .\scripts\dev\demo-cloud-payroll.ps1
#   .\scripts\dev\demo-cloud-payroll.ps1 -BaseUrl https://<api-staging> -Password <mật khẩu demo>
param(
    [string]$BaseUrl = "http://localhost:8080",
    [string]$Password = "Password123",
    [string]$HrEmail = "hr.company@demo.local",
    [string]$ApproverEmail = "hr.approver@demo.local"
)

$ErrorActionPreference = "Stop"
$BaseUrl = $BaseUrl.TrimEnd("/")

function Invoke-Api {
    param([string]$Method, [string]$Path, [string]$Token, $Body, [switch]$AllowNotFound)
    $headers = @{}
    if ($Token) { $headers["Authorization"] = "Bearer " + $Token }
    $json = $null
    if ($null -ne $Body) { $json = $Body | ConvertTo-Json -Compress }
    try {
        if ($null -ne $json) {
            $bytes = [System.Text.Encoding]::UTF8.GetBytes($json)
            return Invoke-RestMethod -Method $Method -Uri ($BaseUrl + $Path) -Headers $headers `
                -ContentType "application/json; charset=utf-8" -Body $bytes
        }
        return Invoke-RestMethod -Method $Method -Uri ($BaseUrl + $Path) -Headers $headers
    } catch {
        $response = $_.Exception.Response
        $status = $null
        $text = $_.Exception.Message
        if ($null -ne $response) {
            $status = [int]$response.StatusCode
            try {
                $reader = New-Object System.IO.StreamReader($response.GetResponseStream(), [System.Text.Encoding]::UTF8)
                $text = $reader.ReadToEnd()
            } catch { }
        }
        if ($AllowNotFound -and $status -eq 404) { return $null }
        $code = $null
        try { $code = ($text | ConvertFrom-Json).code } catch { }
        Write-Host ("LỖI {0} {1} -> HTTP {2} code={3}" -f $Method, $Path, $status, $code)
        Write-Host $text
        exit 1
    }
}

function Get-Token {
    param([string]$Email)
    $result = Invoke-Api -Method Post -Path "/api/auth/login" -Body @{ email = $Email; password = $Password }
    return $result.data.accessToken
}

function Get-Period {
    param([string]$Month, [string]$Token)
    $result = Invoke-Api -Method Get -Path ("/api/payroll/periods/" + $Month) -Token $Token -AllowNotFound
    if ($null -eq $result) { return $null }
    return $result.data
}

# Tháng tính theo giờ Việt Nam.
$today = [DateTime]::UtcNow.AddHours(7).Date
$firstOfMonth = New-Object DateTime($today.Year, $today.Month, 1)
$months = @($firstOfMonth.AddMonths(-3).ToString("yyyy-MM"), $firstOfMonth.AddMonths(-2).ToString("yyyy-MM"))

$hr = Get-Token $HrEmail
$approver = $null

foreach ($month in $months) {
    $base = "/api/payroll/periods/" + $month
    $period = Get-Period $month $hr
    if ($null -eq $period) {
        Write-Host "$month mở kỳ"
        $period = (Invoke-Api -Method Post -Path ($base + "/open") -Token $hr).data
    }
    if ($period.status -eq "OPEN") {
        Write-Host "$month khóa kỳ"
        $period = (Invoke-Api -Method Post -Path ($base + "/lock") -Token $hr).data
    }
    if ($period.status -eq "LOCKED") {
        $calc = (Invoke-Api -Method Post -Path ($base + "/calculate") -Token $hr).data
        Write-Host ("{0} tính lương: {1} phiếu, {2} cảnh báo, {3} lỗi" -f $month, $calc.payslips, $calc.warnings, $calc.errors)
        $period = Get-Period $month $hr
    }
    if ($period.status -eq "CALCULATED" -and -not $period.pendingApproval) {
        Write-Host "$month gửi duyệt"
        $period = (Invoke-Api -Method Post -Path ($base + "/submit") -Token $hr -Body @{ note = "Kỳ lương demo" }).data
    }
    if ($period.status -eq "CALCULATED" -and $period.pendingApproval) {
        if ($null -eq $approver) { $approver = Get-Token $ApproverEmail }
        Write-Host "$month duyệt bởi $ApproverEmail"
        Invoke-Api -Method Post -Path ("/api/approvals/" + $period.approvalRequestId + "/approve") -Token $approver `
            -Body @{ comment = "Đồng ý" } | Out-Null
        $period = Get-Period $month $hr
    }
    if ($period.status -eq "APPROVED") {
        Write-Host "$month phát hành"
        $period = (Invoke-Api -Method Post -Path ($base + "/publish") -Token $hr).data
    }
    Write-Host ("{0}: {1}" -f $month, $period.status)
}
