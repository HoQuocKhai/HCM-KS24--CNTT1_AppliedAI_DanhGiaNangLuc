[CmdletBinding()]
param(
    [string]$BaseUrl = 'http://localhost:8080'
)

# Chỉ chạy trên môi trường phát triển. Mỗi lần chạy tạo một phiếu thử rồi chuyển sang CLOSED.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Net.Http
$client = New-Object System.Net.Http.HttpClient
$client.Timeout = [TimeSpan]::FromSeconds(10)
$script:Checks = 0

function Invoke-Api {
    param([string]$Method, [string]$Path, [object]$Body = $null, [int]$ExpectedStatus = 200)

    $request = [System.Net.Http.HttpRequestMessage]::new(
        [System.Net.Http.HttpMethod]::new($Method), $BaseUrl.TrimEnd('/') + $Path)
    $response = $null
    try {
        if ($null -ne $Body) {
            $json = ConvertTo-Json -InputObject $Body -Depth 8 -Compress
            $request.Content = [System.Net.Http.StringContent]::new(
                $json, [System.Text.Encoding]::UTF8, 'application/json')
        }
        $response = $client.SendAsync($request).GetAwaiter().GetResult()
        $text = $response.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        if ([int]$response.StatusCode -ne $ExpectedStatus) {
            throw "$Method $Path expected HTTP $ExpectedStatus, got $([int]$response.StatusCode): $text"
        }
        if ($text) {
            $parsed = ConvertFrom-Json -InputObject $text
            foreach ($item in $parsed) { Write-Output $item }
        }
    } finally {
        if ($null -ne $response) { $response.Dispose() }
        $request.Dispose()
    }
}

function Assert-Check {
    param([bool]$Condition, [string]$Description)
    if (-not $Condition) { throw "FAIL: $Description" }
    $script:Checks++
    Write-Host "PASS: $Description"
}

try {
    $before = Invoke-Api -Method GET -Path '/api/tickets/stats'
    $ticket = Invoke-Api -Method POST -Path '/api/tickets' -ExpectedStatus 201 -Body @{
        customerEmail = 'Verifier@Example.COM'
        subject = 'Fresher verification demo'
        body = 'Created by scripts/verify-fresher.ps1'
    }
    $ticketId = $ticket.id
    Assert-Check ($ticket.status -eq 'OPEN' -and $ticket.priority -eq 'MEDIUM') 'Create: OPEN and default MEDIUM'
    Assert-Check ($ticket.customerEmail -eq 'verifier@example.com') 'Create: lowercase customer email'

    $errorBody = Invoke-Api -Method PATCH -Path "/api/tickets/$ticketId/status" -ExpectedStatus 409 -Body @{ status = 'CLOSED' }
    Assert-Check ($errorBody.error -eq 'INVALID_TRANSITION' -and $errorBody.status -eq 409) 'B2: OPEN -> CLOSED rejected'
    Assert-Check ($errorBody.path -eq "/api/tickets/$ticketId/status" -and $null -ne $errorBody.timestamp -and
        @($errorBody.PSObject.Properties.Name).Contains('details')) 'Error: ApiError fields present'

    $errorBody = Invoke-Api -Method POST -Path "/api/tickets/$ticketId/assign" -ExpectedStatus 400 -Body @{ assignee = 'not-an-email' }
    Assert-Check ($errorBody.error -eq 'VALIDATION_FAILED' -and $errorBody.details[0].field -eq 'assignee') 'Assign: invalid email rejected'
    $errorBody = Invoke-Api -Method POST -Path '/api/tickets/9223372036854775807/assign' -ExpectedStatus 404 -Body @{ assignee = 'cs5@helpdesk.vn' }
    Assert-Check ($errorBody.error -eq 'NOT_FOUND') 'Assign: missing ticket returns 404'

    $ticket = Invoke-Api -Method POST -Path "/api/tickets/$ticketId/assign" -Body @{ assignee = 'CS5@HelpDesk.VN' }
    Assert-Check ($ticket.status -eq 'IN_PROGRESS' -and $ticket.assignee -eq 'cs5@helpdesk.vn') 'Assign: starts progress and normalizes email'
    $ticket = Invoke-Api -Method GET -Path "/api/tickets/$ticketId"
    Assert-Check ($ticket.assignee -eq 'cs5@helpdesk.vn' -and $ticket.status -eq 'IN_PROGRESS') 'Assign: changes persisted across requests'
    $ticket = Invoke-Api -Method POST -Path "/api/tickets/$ticketId/assign" -Body @{ assignee = 'CS6@HelpDesk.VN' }
    Assert-Check ($ticket.status -eq 'IN_PROGRESS' -and $ticket.assignee -eq 'cs6@helpdesk.vn') 'Assign: reassignment preserves IN_PROGRESS'

    $ticket = Invoke-Api -Method PATCH -Path "/api/tickets/$ticketId/status" -Body @{ status = 'RESOLVED' }
    Assert-Check ($ticket.status -eq 'RESOLVED' -and $null -ne $ticket.resolvedAt) 'B3: resolving sets resolvedAt'
    $errorBody = Invoke-Api -Method POST -Path "/api/tickets/$ticketId/assign" -ExpectedStatus 409 -Body @{ assignee = 'other@helpdesk.vn' }
    Assert-Check ($errorBody.error -eq 'INVALID_STATE') 'Assign: RESOLVED rejected'
    $ticket = Invoke-Api -Method PATCH -Path "/api/tickets/$ticketId/status" -Body @{ status = 'IN_PROGRESS' }
    Assert-Check ($null -eq $ticket.resolvedAt) 'B3: reopening clears resolvedAt'
    $ticket = Invoke-Api -Method PATCH -Path "/api/tickets/$ticketId/status" -Body @{ status = 'RESOLVED' }
    $resolvedAt = $ticket.resolvedAt
    $ticket = Invoke-Api -Method PATCH -Path "/api/tickets/$ticketId/status" -Body @{ status = 'CLOSED' }
    Assert-Check ($ticket.status -eq 'CLOSED' -and $ticket.resolvedAt -eq $resolvedAt) 'Close: preserves resolution timestamp'
    $errorBody = Invoke-Api -Method POST -Path "/api/tickets/$ticketId/assign" -ExpectedStatus 409 -Body @{ assignee = 'other@helpdesk.vn' }
    Assert-Check ($errorBody.error -eq 'INVALID_STATE') 'Assign: CLOSED rejected'

    $page = Invoke-Api -Method GET -Path '/api/tickets?page=0&size=50'
    $items = @($page.content)
    for ($i = 1; $i -lt $items.Count; $i++) {
        $previous = $items[$i - 1]
        $current = $items[$i]
        $correctOrder = ([datetime]$previous.createdAt -gt [datetime]$current.createdAt) -or
            (([datetime]$previous.createdAt -eq [datetime]$current.createdAt) -and ([long]$previous.id -gt [long]$current.id))
        Assert-Check $correctOrder "B1: list order at position $i"
    }

    $after = Invoke-Api -Method GET -Path '/api/tickets/stats'
    Assert-Check ($after.total -eq $before.total + 1) 'Stats: total increases by one'
    Assert-Check (@($after.byStatus.PSObject.Properties).Count -eq 4 -and
        @($after.byPriority.PSObject.Properties).Count -eq 4) 'Stats: all four status and priority keys present'
    foreach ($state in @('OPEN', 'IN_PROGRESS', 'RESOLVED', 'CLOSED')) {
        $increment = if ($state -eq 'CLOSED') { 1 } else { 0 }
        Assert-Check ($after.byStatus.$state -eq $before.byStatus.$state + $increment) "Stats: $state count"
    }
    foreach ($priority in @('LOW', 'MEDIUM', 'HIGH', 'URGENT')) {
        $increment = if ($priority -eq 'MEDIUM') { 1 } else { 0 }
        Assert-Check ($after.byPriority.$priority -eq $before.byPriority.$priority + $increment) "Stats: $priority count"
    }

    $slaLimits = @{ URGENT = 4; HIGH = 24; MEDIUM = 72; LOW = 168 }
    $beforeSla = [datetime]::Now
    $breaches = @(Invoke-Api -Method GET -Path '/api/tickets/sla-breaches')
    $afterSla = [datetime]::Now
    $previousBreach = $null
    foreach ($breach in $breaches) {
        Assert-Check ($breach.status -in @('OPEN', 'IN_PROGRESS')) "SLA: ticket $($breach.id) is active"
        Assert-Check ($breach.slaHours -eq $slaLimits[$breach.priority] -and
            $breach.hoursOpen -gt $breach.slaHours) "SLA: ticket $($breach.id) exceeds its priority threshold"
        $createdAt = [datetime]$breach.createdAt
        $minimumHours = [math]::Floor(($beforeSla - $createdAt).TotalHours)
        $maximumHours = [math]::Floor(($afterSla - $createdAt).TotalHours)
        Assert-Check ($breach.hoursOpen -ge $minimumHours -and $breach.hoursOpen -le $maximumHours) "SLA: ticket $($breach.id) uses whole hours"
        if ($null -ne $previousBreach) {
            $previousDelay = $previousBreach.hoursOpen - $previousBreach.slaHours
            $currentDelay = $breach.hoursOpen - $breach.slaHours
            Assert-Check ($previousDelay -gt $currentDelay -or
                ($previousDelay -eq $currentDelay -and $previousBreach.id -lt $breach.id)) 'SLA: descending delay, ascending ID on ties'
        }
        $previousBreach = $breach
    }

    Write-Host "SUCCESS: $script:Checks checks passed. Demo ticket ID $ticketId remains CLOSED."
    Write-Host 'Restart the application to restore seed data. Exact SLA boundaries are covered by TicketApiTest.'
} finally {
    $client.Dispose()
}
