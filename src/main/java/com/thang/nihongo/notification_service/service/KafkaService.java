package com.thang.nihongo.notification_service.service;

import com.thang.nihongo.notification_service.model.MessageResponseUser;
import jakarta.mail.MessagingException;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Service
public class KafkaService {
    private static final org.slf4j.Logger events = org.slf4j.LoggerFactory.getLogger("nihongo.kafka.activation-mail");
    private final INotificationService notificationService;


    public KafkaService(INotificationService notificationService) {
        this.notificationService = notificationService;
    }


    @KafkaListener(id = "sendEmailActiveGroup", topics = "send-email-active-response", containerFactory = "activationKafkaFactory")
    public void receiveEmailActive(MessageResponseUser messageResponseUser) throws MessagingException {
        events.info("event=received topic=send-email-active-response userId={}", messageResponseUser.getToUserId());
        this.notificationService.sendEmailActive(messageResponseUser);
        events.info("event=delivered topic=send-email-active-response userId={}", messageResponseUser.getToUserId());
    }
}
