package com.thang.nihongo.notification_service.wallet;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nihongo.events.WalletEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
@Service @RequiredArgsConstructor @Slf4j
public class WalletMailDelivery {
    private static final org.slf4j.Logger events = org.slf4j.LoggerFactory.getLogger("nihongo.kafka.wallet-mail");
    // Longer than the configured SMTP connection/read/write timeouts. A crashed worker can be reclaimed.
    private static final long CLAIM_LEASE_SECONDS = 60;
    private final WalletMailInboxRepository inbox;
    private final ObjectMapper mapper;
    private final WalletSuccessMailer mailer;
    private final PlatformTransactionManager transactionManager;

    /** Lets one job run send its receipts over a single SMTP connection; see {@link WalletSuccessMailer#batch()}. */
    public AutoCloseable smtpBatch() { return mailer.batch(); }

    private record Claim(String id, String payload, int attempt) {}

    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    public boolean sendNext() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Claim claim = transaction.execute(status -> {
            var rows = inbox.lockDue(Instant.now(), PageRequest.of(0, 1));
            if (rows.isEmpty()) return null;
            WalletMailInbox row = rows.get(0);
            // Recheck a row returned after waiting for another worker's lock.
            if (row.getSentAt() != null || row.getNextAttemptAt().isAfter(Instant.now())) return null;
            int attempt = Math.addExact(row.getAttempts(), 1);
            row.setAttempts(attempt);
            row.setNextAttemptAt(Instant.now().plusSeconds(CLAIM_LEASE_SECONDS));
            row.setClaimedUntil(row.getNextAttemptAt());
            inbox.saveAndFlush(row);
            return new Claim(row.getEventId(), row.getPayload(), attempt);
        });
        if (claim == null) return false;

        // Release the connection and row lock before waiting on SMTP.
        try {
            mailer.send(mapper.readValue(claim.payload(), WalletEvent.class));
        } catch (Exception e) {
            long delaySeconds = Math.min(3600, 5L << Math.min(claim.attempt(), 10));
            transaction.executeWithoutResult(status ->
                    inbox.retryAt(claim.id(), claim.attempt(), Instant.now().plusSeconds(delaySeconds)));
            events.warn("event=mail-retry eventId={} attempt={} failure={}", claim.id(), claim.attempt(), e.getClass().getSimpleName());
            return true;
        }
        // A stale worker cannot finalize a newer claim; failed commits leave the lease available for retry.
        transaction.executeWithoutResult(status -> inbox.markSent(claim.id(), claim.attempt(), Instant.now()));
        events.info("event=mail-delivered eventId={} attempt={}", claim.id(), claim.attempt());
        return true;
    }
}
