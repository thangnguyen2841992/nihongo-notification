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
    @Scheduled(fixedDelayString = "${wallet.mail.retry-delay-ms:2000}")
    public void run() {
        try { for (int i = 0; i < 10 && !Thread.currentThread().isInterrupted(); i++) if (!delivery.sendNext()) break; }
        catch (RuntimeException e) { log.warn("Wallet mail queue unavailable; retrying on next scheduled run"); }
    }
    // Keep the inbox (de-duplication key per event) long enough to cover Kafka redelivery, then trim it.
    @Scheduled(initialDelayString = "${wallet.mail.cleanup-initial-delay-ms:600000}", fixedDelayString = "${wallet.mail.cleanup-delay-ms:3600000}")
    public void cleanup() {
        var cutoff = java.time.Instant.now().minus(java.time.Duration.ofDays(Math.max(1, retentionDays)));
        try { for (int i = 0; i < 100 && inbox.removeSentBefore(cutoff) == 500; i++) { } }
        catch (RuntimeException e) { log.warn("Wallet mail inbox cleanup unavailable; retrying on next scheduled run"); }
    }
}
