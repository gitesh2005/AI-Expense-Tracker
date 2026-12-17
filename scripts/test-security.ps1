[CmdletBinding()]
param([string]$MavenRepository)

$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $false

$repository = Split-Path -Parent $PSScriptRoot
$context = & docker context show
if ($LASTEXITCODE -ne 0 -or !$context) { throw 'A local Docker context is required.' }
$endpoint = & docker context inspect $context --format '{{.Endpoints.docker.Host}}'
if ($LASTEXITCODE -ne 0 -or $endpoint -notmatch '^(npipe|unix)://') {
    throw 'Use Docker Desktop or another local Docker socket for the disposable fixture.'
}

$image = 'mongo:8.0.40@sha256:409c6c0c62512e19f2b24460e17d5114ed147d555ef4b782d72c902cb816c81c'
$mongo = $null
$oldPort = $env:AUTHORIZATION_TEST_MONGO_PORT
$oldFailpoints = $env:AUTHORIZATION_TEST_MONGO_FAILPOINTS
$mavenOptions = @('-B', '-ntp')
if ($MavenRepository) {
    $mavenOptions += "-Dmaven.repo.local=$((Resolve-Path -LiteralPath $MavenRepository).Path)"
}
$mongoUri = 'mongodb://127.0.0.1:27017/admin?directConnection=true&serverSelectionTimeoutMS=500'

function Wait-ForMongo([string]$Expression) {
    for ($attempt = 0; $attempt -lt 24; $attempt++) {
        & docker --context $context exec $mongo mongosh --quiet $mongoUri --eval $Expression *> $null
        if ($LASTEXITCODE -eq 0) { return }
        Start-Sleep -Seconds 1
    }
    throw 'The disposable MongoDB did not become ready.'
}

Push-Location -LiteralPath $repository
try {
    $fixture = @('--publish', '127.0.0.1::27017', '--tmpfs', '/data/db:rw,mode=1777', $image,
        '--bind_ip_all', '--replSet', 'expense-test', '--setParameter', 'enableTestCommands=1')
    $mongo = & docker --context $context run --detach --rm @fixture
    if ($LASTEXITCODE -ne 0 -or $mongo -notmatch '^[a-f0-9]{64}$') {
        throw 'Unable to start the disposable MongoDB container.'
    }
    Wait-ForMongo 'quit(db.adminCommand({ping: 1}).ok === 1 ? 0 : 1)'
    $init = 'quit(rs.initiate({_id:''expense-test'',members:[{_id:0,host:''localhost:27017''}]}).ok === 1 ? 0 : 1)'
    & docker --context $context exec $mongo mongosh --quiet $mongoUri --eval $init
    if ($LASTEXITCODE -ne 0) { throw 'The disposable replica set could not be initialized.' }
    Wait-ForMongo 'quit(db.hello().isWritablePrimary ? 0 : 1)'
    $binding = & docker --context $context port $mongo '27017/tcp'
    if ($LASTEXITCODE -ne 0 -or $binding -notmatch '^127[.]0[.]0[.]1:(\d+)$') {
        throw 'Expected MongoDB to bind only to a loopback host port.'
    }
    $env:AUTHORIZATION_TEST_MONGO_PORT = $Matches[1]
    $env:AUTHORIZATION_TEST_MONGO_FAILPOINTS = 'true'

    $started = [DateTime]::UtcNow
    if ($env:OS -eq 'Windows_NT') {
        & '.\mvnw.cmd' @mavenOptions verify
    } else {
        & sh ./mvnw @mavenOptions verify
    }
    if ($LASTEXITCODE -ne 0) { throw "Maven verification failed (exit $LASTEXITCODE)." }

    $reports = @(Get-ChildItem -LiteralPath 'target/surefire-reports' -Filter 'TEST-*.xml' -File |
        Where-Object { $_.LastWriteTimeUtc -ge $started })
    if ('TEST-com.gitu.expense_tracker.ExpenseAuthorizationTest.xml' -notin $reports.Name) {
        throw 'The database authorization and transaction suite did not produce a fresh report.'
    }
    $total = 0
    foreach ($report in $reports) {
        [xml]$results = Get-Content -LiteralPath $report.FullName -Raw
        if ([int]$results.testsuite.skipped -ne 0) { throw "Tests were skipped in $($report.Name)." }
        $total += [int]$results.testsuite.tests
    }
    if ($total -eq 0) { throw 'No tests were executed.' }
    Write-Output "Full security suite verified $total tests with zero skips."
} finally {
    $env:AUTHORIZATION_TEST_MONGO_PORT = $oldPort
    $env:AUTHORIZATION_TEST_MONGO_FAILPOINTS = $oldFailpoints
    if ($mongo -match '^[a-f0-9]{64}$') {
        & docker --context $context stop --time 3 $mongo | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning 'Could not stop the disposable MongoDB container.' }
    }
    Pop-Location
}
