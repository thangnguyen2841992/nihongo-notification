package com.thang.nihongo.notification_service.expense;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import java.time.Duration;
import java.time.Instant;

@Component @RequiredArgsConstructor @Slf4j
@ConditionalOnProperty(name = "expense.mail.enabled", havingValue = "true", matchIfMissing = true)
public class ExpenseMailJob {
    private final ExpenseMailDelivery delivery;
    private final ExpenseMailInboxRepository inbox;
    @Value("${expense.mail.retention-days:30}") private int retentionDays = 30;
    @Value("${expense.mail.max-idle-ms:30000}") private long maxIdleMs = 30_000;
    private volatile long idleUntil;
    private volatile boolean woken;

    @TransactionalEventListener(fallbackExecution = true)
    public void queued(ExpenseMailConsumer.Queued event) { woken = true; }

    @Scheduled(fixedDelayString = "${expense.mail.retry-delay-ms:1000}")
    public void run() {
        if (!woken && System.currentTimeMillis() < idleUntil) return;
        woken = false;
        try {
            for (int i = 0; i < 10 && !Thread.currentThread().isInterrupted(); i++) {
                if (!delivery.sendNext()) { idleUntil = System.currentTimeMillis() + idleMillis(); return; }
            }
        } catch (RuntimeException e) { log.warn("Expense mail queue unavailable; retrying on next scheduled run"); }
    }

    private long idleMillis() {
        long limit = Math.max(0, maxIdleMs);
        Instant next = inbox.nextAttemptAt();
        return next == null ? limit : Math.max(0, Math.min(limit, Duration.between(Instant.now(), next).toMillis()));
    }

    @Scheduled(initialDelayString = "${expense.mail.cleanup-initial-delay-ms:600000}", fixedDelayString = "${expense.mail.cleanup-delay-ms:3600000}")
    public void cleanup() {
        Instant cutoff = Instant.now().minus(Duration.ofDays(Math.max(1, retentionDays)));
        try { for (int i = 0; i < 100 && inbox.removeSentBefore(cutoff) == 500; i++) { } }
        catch (RuntimeException e) { log.warn("Expense mail inbox cleanup unavailable; retrying on next scheduled run"); }
    }
}
