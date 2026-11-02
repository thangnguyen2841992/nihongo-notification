package com.thang.nihongo.notification_service.expense;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nihongo.events.BudgetAlertEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

@Service @RequiredArgsConstructor
public class ExpenseMailConsumer {
    private static final org.slf4j.Logger events = org.slf4j.LoggerFactory.getLogger("nihongo.kafka.expense-mail");
    private final ObjectMapper mapper;
    private final ExpenseMailInboxRepository inbox;
    private final ApplicationEventPublisher queued;

    /** Published with the inbox insert; {@link ExpenseMailJob} wakes up after the transaction commits. */
    public record Queued() {}

    @KafkaListener(topics = "${expense.events.topic:expense.events.v1}", groupId = "expense-alert-email-v1",
            containerFactory = "expenseMailKafkaFactory", autoStartup = "${expense.mail.enabled:true}")
    @Transactional(rollbackFor = Exception.class)
    public void receive(String payload) throws Exception {
        BudgetAlertEvent event = mapper.readValue(payload, BudgetAlertEvent.class);
        if (event.email() == null) {
            // The token had no email claim; the in-app notice is the only channel.
            events.info("event=skipped-no-email eventId={} type={}", event.eventId(), event.type());
            return;
        }
        inbox.enqueueOnce(event.eventId(), payload, Instant.now());
        queued.publishEvent(new Queued());
        events.info("event=enqueued eventId={} type={} month={}", event.eventId(), event.type(), event.month());
    }
}
