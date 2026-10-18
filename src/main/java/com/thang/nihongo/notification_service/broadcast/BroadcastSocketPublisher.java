package com.thang.nihongo.notification_service.broadcast;

import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BroadcastSocketPublisher {
    private final SimpMessagingTemplate messaging;

    public void publish(BroadcastController.Notice notice) {
        messaging.convertAndSend("/topic/broadcast/" + notice.audience().toLowerCase(), notice);
    }
}
