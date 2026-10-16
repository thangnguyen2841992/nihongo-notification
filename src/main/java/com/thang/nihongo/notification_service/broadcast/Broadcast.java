package com.thang.nihongo.notification_service.broadcast;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;

@Entity @Getter @Setter
@Table(name = "admin_broadcast", indexes = @Index(name = "idx_broadcast_audience_created", columnList = "audience,createdAt,id"))
public class Broadcast {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable = false, length = 160) private String title;
    @Column(nullable = false, length = 4000) private String content;
    @Column(nullable = false, length = 10) private String audience;
    @Column(nullable = false, length = 255) private String actor;
    @Column(nullable = false) private Instant createdAt;
}
