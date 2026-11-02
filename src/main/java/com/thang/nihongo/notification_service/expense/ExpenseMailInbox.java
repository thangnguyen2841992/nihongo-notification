package com.thang.nihongo.notification_service.expense;

import jakarta.persistence.*;
import lombok.*;
import java.time.Instant;

/** One row per budget alert event: the de-duplication key against Kafka redelivery and the retry queue. */
@Entity @Table(name = "expense_mail_inbox", indexes = @Index(name = "idx_expense_mail_due", columnList = "sent_at,next_attempt_at"))
@Getter @Setter @NoArgsConstructor
public class ExpenseMailInbox {
    @Id @Column(length = 36) private String eventId;
    @Lob @Column(nullable = false, columnDefinition = "TEXT") private String payload;
    @Column(nullable = false) private Instant receivedAt;
    @Column(name = "next_attempt_at", nullable = false) private Instant nextAttemptAt;
    @Column(name = "sent_at") private Instant sentAt;
    private int attempts;
    private Instant claimedUntil;
}
