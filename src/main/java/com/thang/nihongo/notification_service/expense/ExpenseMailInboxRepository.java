package com.thang.nihongo.notification_service.expense;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.List;

public interface ExpenseMailInboxRepository extends JpaRepository<ExpenseMailInbox, String> {
    @org.springframework.transaction.annotation.Transactional
    @Modifying
    @Query(value = "DELETE FROM expense_mail_inbox WHERE sent_at IS NOT NULL AND sent_at < :cutoff LIMIT 500", nativeQuery = true)
    int removeSentBefore(@Param("cutoff") Instant cutoff);

    @Modifying
    @Query(value = "INSERT INTO expense_mail_inbox (event_id, payload, received_at, next_attempt_at, attempts) VALUES (:id, :payload, :now, :now, 0) ON DUPLICATE KEY UPDATE event_id = event_id", nativeQuery = true)
    void enqueueOnce(@Param("id") String id, @Param("payload") String payload, @Param("now") Instant now);

    @Query("select min(m.nextAttemptAt) from ExpenseMailInbox m where m.sentAt is null")
    Instant nextAttemptAt();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from ExpenseMailInbox m where m.sentAt is null and m.nextAttemptAt <= :now order by m.receivedAt, m.eventId")
    List<ExpenseMailInbox> lockDue(@Param("now") Instant now, Pageable page);

    @Modifying
    @Query("update ExpenseMailInbox m set m.sentAt = :sentAt, m.claimedUntil = null where m.eventId = :id and m.attempts = :attempt and m.sentAt is null")
    int markSent(@Param("id") String id, @Param("attempt") int attempt, @Param("sentAt") Instant sentAt);

    @Modifying
    @Query("update ExpenseMailInbox m set m.nextAttemptAt = :retryAt, m.claimedUntil = null where m.eventId = :id and m.attempts = :attempt and m.sentAt is null")
    int retryAt(@Param("id") String id, @Param("attempt") int attempt, @Param("retryAt") Instant retryAt);
}
