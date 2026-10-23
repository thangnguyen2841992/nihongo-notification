package com.thang.nihongo.notification_service.wallet;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.List;
public interface WalletMailInboxRepository extends JpaRepository<WalletMailInbox, String> {
    long countBySentAtIsNull();
    // Sent receipts older than the Kafka redelivery horizon are removed in bounded batches.
    @org.springframework.transaction.annotation.Transactional
    @Modifying
    @Query(value = "DELETE FROM wallet_mail_inbox WHERE sent_at IS NOT NULL AND sent_at < :cutoff LIMIT 500", nativeQuery = true)
    int removeSentBefore(@Param("cutoff") Instant cutoff);
    org.springframework.data.domain.Page<WalletMailInbox> findBySentAtIsNullOrderByReceivedAtAscEventIdAsc(Pageable page);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select m from WalletMailInbox m where m.eventId=:id") java.util.Optional<WalletMailInbox> lock(String id);
    // Use the same application UTC clock as lockDue; the DB session may be UTC+7.
    @Modifying
    @Query(value = "INSERT INTO wallet_mail_inbox (event_id, deposit_id, payload, received_at, next_attempt_at, attempts) VALUES (:id, :deposit, :payload, :now, :now, 0) ON DUPLICATE KEY UPDATE event_id = event_id", nativeQuery = true)
    void enqueueOnce(@Param("id") String id, @Param("deposit") Long deposit, @Param("payload") String payload, @Param("now") Instant now);
    // Claims move nextAttemptAt to the lease end, so this is also when an in-flight claim could be retried.
    @Query("select min(m.nextAttemptAt) from WalletMailInbox m where m.sentAt is null")
    Instant nextAttemptAt();
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select m from WalletMailInbox m where m.sentAt is null and m.nextAttemptAt <= :now order by m.receivedAt, m.eventId")
    List<WalletMailInbox> lockDue(@Param("now") Instant now, Pageable page);

    @Modifying
    @Query("update WalletMailInbox m set m.sentAt = :sentAt,m.claimedUntil=null where m.eventId = :id and m.attempts = :attempt and m.sentAt is null")
    int markSent(@Param("id") String id, @Param("attempt") int attempt, @Param("sentAt") Instant sentAt);

    @Modifying
    @Query("update WalletMailInbox m set m.nextAttemptAt = :retryAt,m.claimedUntil=null where m.eventId = :id and m.attempts = :attempt and m.sentAt is null")
    int retryAt(@Param("id") String id, @Param("attempt") int attempt, @Param("retryAt") Instant retryAt);
}
