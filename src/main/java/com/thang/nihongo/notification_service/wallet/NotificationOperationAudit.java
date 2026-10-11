package com.thang.nihongo.notification_service.wallet;
import jakarta.persistence.*;import lombok.*;import java.time.Instant;
@Entity @Getter @Setter
public class NotificationOperationAudit {
 @Id @GeneratedValue(strategy=GenerationType.IDENTITY) private Long id;
 @Column(nullable=false,length=36) private String actor;
 @Column(nullable=false,length=36) private String eventId;
 @Column(nullable=false,length=500) private String reason;
 @Column(nullable=false) private Instant createdAt;
}
