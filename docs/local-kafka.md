# Local Kafka on this Windows workspace

Kafka is installed directly at `C:/Users/thang/Downloads/kafka` (4.3.1). Spring services running on Windows should use `KAFKA_BOOTSTRAP_SERVERS=127.0.0.1:9092`. This installation does not require Docker Desktop.

During recovery on 2026-10-12, six expired metadata checkpoints ending in `.checkpoint.deleted` had the Windows ReadOnly attribute and prevented startup. They were moved to `.local/startup-check/kafka-recovery-backup`; the current checkpoints and topic data were retained. Do not format the storage directory or delete `__cluster_metadata-0` to fix connection failures.

Another Windows error occurred when the compaction cleaner attempted to rename an open `.timeindex.cleaned` file to `.timeindex.swap`. The current development process uses an explicit `log.cleaner.enable=false` override. This is temporary: compacted topics, including consumer offsets, grow without compaction. For longer-term operation, run Kafka on Linux/WSL or a Linux container and enable compaction normally. The original `server.properties` has not been changed.

To start the current installation again from the workspace root:

```powershell
./notification-service/scripts/start-local-kafka.ps1 -WindowsCleanerWorkaround
```

The script starts Java in the background, binds the broker/controller listeners to loopback, does not reset storage, and skips starting a second process if port 9092 is already listening. Logs are in `.local/startup-check/kafka.stdout.log` and `kafka.stderr.log`. Read the startup logs if the port does not become available; a listening port alone is not a Kafka protocol health check.

The active server database was verified using `SELECT VERSION(), @@version_comment`: MariaDB 11.4.10. The three services previously using MySQL Connector/J now use MariaDB Connector/J. The MariaDB driver successfully reads SQL keyword metadata, resolving the previous `Unknown column 'RESERVED' in 'WHERE'` diagnostic on this server. Reload Maven and restart those services to replace the old driver in their running classpaths.
