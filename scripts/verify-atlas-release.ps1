param(
    [Parameter(Mandatory)][ValidateSet('OutsideAtlas', 'ProductionRead', 'SelfTest')][string]$Mode,
    [ValidateRange(10, 120)][int]$TimeoutSeconds = 105
)

$ErrorActionPreference = 'Stop'

function Test-DatabaseLookupResponse($status, $contentType, $body) {
    if ($status -ne 401 -or [string]$contentType -notmatch '^application/json(?:;|$)') { return $false }
    try { $errorBody = $body | ConvertFrom-Json -ErrorAction Stop } catch { return $false }
    # The deployed AuthService emits this exact error only after UserRepository.findByEmail completes.
    return ($errorBody.status -eq 401 -and $errorBody.path -ceq '/api/auth/login' -and
        $errorBody.message -ceq 'Invalid email or password')
}

if ($Mode -eq 'SelfTest') {
    $fixtures = @(
        @{ Status = 401; Type = 'application/json'; Body = '{"status":401,"path":"/api/auth/login","message":"Invalid email or password"}'; Expected = $true },
        @{ Status = 401; Type = 'application/json'; Body = '{"status":401,"path":"/api/expenses","message":"Invalid email or password"}'; Expected = $false },
        @{ Status = 401; Type = 'application/json'; Body = '{"status":401,"path":"/api/auth/login","message":"Authentication is required"}'; Expected = $false },
        @{ Status = 401; Type = 'text/html'; Body = '<html>401</html>'; Expected = $false },
        @{ Status = 503; Type = 'application/json'; Body = '{"status":401,"path":"/api/auth/login","message":"Invalid email or password"}'; Expected = $false },
        @{ Status = 401; Type = 'application/json'; Body = 'tool call error'; Expected = $false }
    )
    foreach ($fixture in $fixtures) {
        if ((Test-DatabaseLookupResponse $fixture.Status $fixture.Type $fixture.Body) -ne $fixture.Expected) {
            throw 'Database lookup response classification failed.'
        }
    }
    [pscustomobject]@{ Cases = $fixtures.Count; Passed = $true } | ConvertTo-Json -Compress
    return
}

if ($Mode -eq 'ProductionRead') {
    $origin = 'https://ai-expense-tracker-frontend.netlify.app'
    $body = @{
        email = 'release-probe-' + [Guid]::NewGuid().ToString('N') + '@example.invalid'
        password = 'Synthetic-nonaccount-read-only-01!'
    } | ConvertTo-Json -Compress
    $started = [DateTimeOffset]::UtcNow
    $result = [ordered]@{ StartedAt = $started.ToString('o'); HttpStatus = 0; DatabaseLookupResponse = $false; ExactOrigin = $false; TransportError = $null }
    try {
        $reply = Invoke-WebRequest -Uri 'https://ai-expense-tracker-ow9p.onrender.com/api/auth/login' -Method Post `
            -Headers @{ Origin = $origin } -ContentType 'application/json' -Body $body -MaximumRedirection 0 `
            -SkipHttpErrorCheck -TimeoutSec $TimeoutSeconds
        $result.HttpStatus = [int]$reply.StatusCode
        $result.ExactOrigin = $reply.Headers['Access-Control-Allow-Origin'] -contains $origin
        $result.DatabaseLookupResponse = Test-DatabaseLookupResponse $reply.StatusCode ($reply.Headers['Content-Type'] -join ',') $reply.Content
    } catch {
        $result.TransportError = $_.Exception.GetType().Name
    }
    $result.FinishedAt = [DateTimeOffset]::UtcNow.ToString('o')
    $result | ConvertTo-Json -Compress
    return
}

$targets = @(Resolve-DnsName -Name '_mongodb._tcp.expensetracker.mtmf6nn.mongodb.net' -Type SRV | Where-Object Type -eq SRV)
if ($targets.Count -ne 3 -or @($targets | Where-Object { $_.NameTarget -notmatch '\.mtmf6nn\.mongodb\.net\.?$' -or $_.Port -ne 27017 }).Count) {
    throw 'The expected Atlas replica set did not resolve.'
}
$sockets = @($targets | ForEach-Object {
    $client = [Net.Sockets.TcpClient]::new()
    $hostName = $_.NameTarget.TrimEnd('.')
    [pscustomobject]@{ Client = $client; HostName = $hostName; Connect = $client.ConnectAsync($hostName, $_.Port); TLS = $null }
})
try {
    try { [void][Threading.Tasks.Task]::WaitAll([Threading.Tasks.Task[]]$sockets.Connect, 3800) } catch [AggregateException] { }
    $connected = @($sockets | Where-Object { $_.Client.Connected })
    if ($connected.Count) {
        $handshakes = @($connected | ForEach-Object {
            $_.TLS = [Net.Security.SslStream]::new($_.Client.GetStream())
            $_.TLS.AuthenticateAsClientAsync($_.HostName)
        })
        try { [void][Threading.Tasks.Task]::WaitAll([Threading.Tasks.Task[]]$handshakes, 3800) } catch [AggregateException] { }
    }
    [pscustomobject]@{
        Resolved = $targets.Count
        TcpConnected = $connected.Count
        TlsAuthenticated = @($sockets | Where-Object { $_.TLS -and $_.TLS.IsAuthenticated }).Count
        CheckedAt = [DateTimeOffset]::UtcNow.ToString('o')
    } | ConvertTo-Json -Compress
} finally {
    foreach ($socket in $sockets) {
        if ($socket.TLS) { $socket.TLS.Dispose() }
        $socket.Client.Dispose()
    }
}
