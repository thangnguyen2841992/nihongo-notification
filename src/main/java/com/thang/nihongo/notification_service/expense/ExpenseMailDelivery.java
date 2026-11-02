package com.thang.nihongo.notification_service.expense;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nihongo.events.BudgetAlertEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;

/** Claim → SMTP → mark, with the same lease and retry rules as {@code WalletMailDelivery}. */
@Service @RequiredArgsConstructor
public class ExpenseMailDelivery {
    private static final org.slf4j.Logger events = org.slf4j.LoggerFactory.getLogger("nihongo.kafka.expense-mail");
    private static final long CLAIM_LEASE_SECONDS = 60;
    private final ExpenseMailInboxRepository inbox;
    private final ObjectMapper mapper;
    private final ExpenseAlertMailer mailer;
    private final PlatformTransactionManager transactionManager;

    private record Claim(String id, String payload, int attempt) {}

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean sendNext() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        Claim claim = transaction.execute(status -> {
            var rows = inbox.lockDue(Instant.now(), PageRequest.of(0, 1));
            if (rows.isEmpty()) return null;
            ExpenseMailInbox row = rows.get(0);
            if (row.getSentAt() != null || row.getNextAttemptAt().isAfter(Instant.now())) return null;
            int attempt = Math.addExact(row.getAttempts(), 1);
            row.setAttempts(attempt);
            row.setNextAttemptAt(Instant.now().plusSeconds(CLAIM_LEASE_SECONDS));
            row.setClaimedUntil(row.getNextAttemptAt());
            inbox.saveAndFlush(row);
            return new Claim(row.getEventId(), row.getPayload(), attempt);
        });
        if (claim == null) return false;
        try {
            mailer.send(mapper.readValue(claim.payload(), BudgetAlertEvent.class));
        } catch (Exception e) {
            long delaySeconds = Math.min(3600, 5L << Math.min(claim.attempt(), 10));
            transaction.executeWithoutResult(status ->
                    inbox.retryAt(claim.id(), claim.attempt(), Instant.now().plusSeconds(delaySeconds)));
            events.warn("event=mail-retry eventId={} attempt={} failure={}", claim.id(), claim.attempt(), e.getClass().getSimpleName());
            return true;
        }
        transaction.executeWithoutResult(status -> inbox.markSent(claim.id(), claim.attempt(), Instant.now()));
        events.info("event=mail-delivered eventId={} attempt={}", claim.id(), claim.attempt());
        return true;
    }
}
