package com.thang.nihongo.notification_service.wallet;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nihongo.events.WalletEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service @RequiredArgsConstructor
public class WalletMailConsumer {
    private static final org.slf4j.Logger events = org.slf4j.LoggerFactory.getLogger("nihongo.kafka.wallet-mail");
    private final ObjectMapper mapper;
    private final WalletMailInboxRepository inbox;
    private final org.springframework.context.ApplicationEventPublisher queued;
    /** Published with the inbox insert; {@link WalletMailJob} wakes up after the transaction commits. */
    public record Queued() {}
    @KafkaListener(topics = "${wallet.events.topic:wallet.events.v1}", groupId = "wallet-success-email-v1",
        containerFactory = "walletMailKafkaFactory", autoStartup = "${wallet.mail.enabled:true}")
    @Transactional(rollbackFor = Exception.class)
    public void receive(String payload) throws Exception {
        WalletEvent event = mapper.readValue(payload, WalletEvent.class);
        if ("APPROVED".equals(event.type()) || "REJECTED".equals(event.type())) {
            inbox.enqueueOnce(event.eventId(), event.depositId(), payload, java.time.Instant.now());
            queued.publishEvent(new Queued());
            if (org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()) {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                    new org.springframework.transaction.support.TransactionSynchronization() {
                        @Override public void afterCommit() { events.info("event=enqueued eventId={} depositId={} type={}", event.eventId(), event.depositId(), event.type()); }
                    });
            } else { events.info("event=enqueued eventId={} depositId={} type={}", event.eventId(), event.depositId(), event.type()); }
        }
        // Offset is committed only after the durable inbox transaction returns successfully.
    }
}
