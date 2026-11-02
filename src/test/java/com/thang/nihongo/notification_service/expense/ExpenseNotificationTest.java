package com.thang.nihongo.notification_service.expense;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nihongo.events.BudgetAlertEvent;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.mail.javamail.JavaMailSender;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import java.time.Instant;
import java.util.Properties;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExpenseNotificationTest {
    final ObjectMapper mapper = new ObjectMapper();

    BudgetAlertEvent event(String type, String email, long total) {
        return new BudgetAlertEvent(1, UUID.randomUUID().toString(), type, "owner", email, "2026-11",
                1_000_000, total, (int) (total * 100 / 1_000_000), 80, Instant.now().toString());
    }

    @Test void queuesAlertsWithARecipientOnce() throws Exception {
        var inbox = mock(ExpenseMailInboxRepository.class);
        var event = event("WARNING", "owner@example.com", 850_000);
        String payload = mapper.writeValueAsString(event);
        new ExpenseMailConsumer(mapper, inbox, mock(ApplicationEventPublisher.class)).receive(payload);
        verify(inbox).enqueueOnce(eq(event.eventId()), eq(payload), any());
    }

    @Test void alertWithoutEmailIsOnlyRealtime() throws Exception {
        var inbox = mock(ExpenseMailInboxRepository.class);
        new ExpenseMailConsumer(mapper, inbox, mock(ApplicationEventPublisher.class))
                .receive(mapper.writeValueAsString(event("EXCEEDED", null, 1_200_000)));
        verifyNoInteractions(inbox);
    }

    @Test void malformedContractIsRejected() {
        var inbox = mock(ExpenseMailInboxRepository.class);
        var consumer = new ExpenseMailConsumer(mapper, inbox, mock(ApplicationEventPublisher.class));
        assertThrows(Exception.class, () -> consumer.receive("{\"version\":1,\"type\":\"SPAM\"}"));
        verifyNoInteractions(inbox);
    }

    @Test void subjectsSayWhatHappened() {
        assertEquals("Bạn đã chi 85% hạn mức tháng 11/2026", ExpenseAlertMailer.subject(event("WARNING", null, 850_000)));
        assertEquals("Bạn đã vượt hạn mức chi tiêu tháng 11/2026", ExpenseAlertMailer.subject(event("EXCEEDED", null, 1_200_000)));
    }

    @Test void rendersTheEmailWithAmountsAndLink() throws Exception {
        var sender = mock(JavaMailSender.class);
        var message = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(message);
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/"); resolver.setSuffix(".html");
        resolver.setTemplateMode("HTML"); resolver.setCharacterEncoding("UTF-8");
        var templates = new SpringTemplateEngine(); templates.setTemplateResolver(resolver);
        var mailer = new ExpenseAlertMailer(sender, templates, "noreply@example.com", "https://app.example.com/");

        mailer.send(event("EXCEEDED", "owner@example.com", 1_200_000));
        verify(sender).send(message);
        assertEquals("Bạn đã vượt hạn mức chi tiêu tháng 11/2026", message.getSubject());
        String html = message.getContent().toString();
        assertTrue(html.contains("https://app.example.com/user/expenses?month=2026-11"));
        assertTrue(html.contains("1.200.000"));
        assertTrue(html.contains("Vượt"));
        assertFalse(html.contains("Còn lại"));
    }
}
