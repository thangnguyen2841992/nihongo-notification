[CmdletBinding()]
param(
    [string]$KafkaHome = (Join-Path $env:USERPROFILE 'Downloads/kafka'),
    [switch]$WindowsCleanerWorkaround
)
$ErrorActionPreference = 'Stop'
$kafkaInstall = (Resolve-Path -LiteralPath $KafkaHome).Path
$kafkaConfig = Join-Path $kafkaInstall 'config/server.properties'
if (!(Test-Path -LiteralPath $kafkaConfig)) { throw 'Kafka server.properties is missing.' }
$tcp = [System.Net.Sockets.TcpClient]::new()
try {
    $tcp.Connect('127.0.0.1', 9092)
    Write-Output 'Port 9092 is already listening. A second Kafka process was not started.'
    return
} catch { } finally { $tcp.Dispose() }

$workspace = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '../..')).Path
$diagnostics = Join-Path $workspace '.local/startup-check'
[System.IO.Directory]::CreateDirectory($diagnostics) | Out-Null
$javaExecutable = (Get-Command java -ErrorAction Stop).Source
$arguments = @(
    '-Xms256m', '-Xmx1g', '-Djava.net.preferIPv4Stack=true',
    ('-Dkafka.logs.dir="' + (Join-Path $kafkaInstall 'logs') + '"'),
    ('-Dlog4j2.configurationFile="' + (Join-Path $kafkaInstall 'config/log4j2.yaml') + '"'),
    '-cp', ('"' + (Join-Path $kafkaInstall 'libs/*') + '"'),
    'kafka.Kafka', ('"' + $kafkaConfig + '"'),
    '--override', 'listeners=PLAINTEXT://127.0.0.1:9092,CONTROLLER://127.0.0.1:9093'
)
if ($WindowsCleanerWorkaround) {
    Write-Warning 'Development workaround: compaction is disabled; compacted topics will grow. Use normal cleaner settings on Linux/WSL.'
    $arguments += @('--override', 'log.cleaner.enable=false')
}
$broker = Start-Process -FilePath $javaExecutable -ArgumentList $arguments -WorkingDirectory $kafkaInstall -WindowStyle Hidden -RedirectStandardOutput (Join-Path $diagnostics 'kafka.stdout.log') -RedirectStandardError (Join-Path $diagnostics 'kafka.stderr.log') -PassThru
Write-Output "Started local Kafka PID $($broker.Id). Startup logs: $diagnostics"
