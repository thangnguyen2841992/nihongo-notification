package com.thang.nihongo.notification_service.broadcast;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class BroadcastSocketPublisherTest {
    @Test
    void publishesToTheAudienceTopic() {
        var messaging = mock(SimpMessagingTemplate.class);
        var publisher = new BroadcastSocketPublisher(messaging);
        var notice = new BroadcastController.Notice(7L, "Lịch học", "Bắt đầu lúc 9 giờ", "USER", Instant.now());

        publisher.publish(notice);

        verify(messaging).convertAndSend("/topic/broadcast/user", notice);
    }
}
