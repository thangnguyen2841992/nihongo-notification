package com.thang.nihongo.notification_service.wallet;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component @RequiredArgsConstructor @Slf4j
@ConditionalOnProperty(name = "wallet.mail.enabled", havingValue = "true", matchIfMissing = true)
public class WalletMailJob {
    private final WalletMailDelivery delivery;
    private final WalletMailInboxRepository inbox;
    @org.springframework.beans.factory.annotation.Value("${wallet.mail.retention-days:30}") private int retentionDays = 30;
    // Empty inbox: do not ask the database again until the earliest retry, at most this long. Events consumed by
    // this instance wake the job right after the inbox insert commits.
    @org.springframework.beans.factory.annotation.Value("${wallet.mail.max-idle-ms:30000}") private long maxIdleMs = 30_000;
    private volatile long idleUntil;
    private volatile boolean woken;

    @org.springframework.transaction.event.TransactionalEventListener(fallbackExecution = true)
    public void queued(WalletMailConsumer.Queued event) { woken = true; }

    @Scheduled(fixedDelayString = "${wallet.mail.retry-delay-ms:1000}")
    public void run() {
        if (!woken && System.currentTimeMillis() < idleUntil) return;
        woken = false;
        // Up to 10 receipts per run share one SMTP connection, opened only when the first one is actually sent.
        try (AutoCloseable smtp = delivery.smtpBatch()) {
            for (int i = 0; i < 10 && !Thread.currentThread().isInterrupted(); i++) {
                if (!delivery.sendNext()) { idleUntil = System.currentTimeMillis() + idleMillis(); return; }
            }
        }
        catch (Exception e) { log.warn("Wallet mail queue unavailable; retrying on next scheduled run"); }
    }

    private long idleMillis() {
        long limit = Math.max(0, maxIdleMs);
        var next = inbox.nextAttemptAt();
        return next == null ? limit : Math.max(0, Math.min(limit, java.time.Duration.between(java.time.Instant.now(), next).toMillis()));
    }
    // Keep the inbox (de-duplication key per event) long enough to cover Kafka redelivery, then trim it.
    @Scheduled(initialDelayString = "${wallet.mail.cleanup-initial-delay-ms:600000}", fixedDelayString = "${wallet.mail.cleanup-delay-ms:3600000}")
    public void cleanup() {
        var cutoff = java.time.Instant.now().minus(java.time.Duration.ofDays(Math.max(1, retentionDays)));
        try { for (int i = 0; i < 100 && inbox.removeSentBefore(cutoff) == 500; i++) { } }
        catch (RuntimeException e) { log.warn("Wallet mail inbox cleanup unavailable; retrying on next scheduled run"); }
    }
}
