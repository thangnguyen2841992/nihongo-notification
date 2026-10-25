package com.thang.nihongo.notification_service.wallet;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nihongo.events.WalletEvent;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WalletNotificationTest {
    final ObjectMapper mapper = new ObjectMapper();
    WalletEvent event(String type) {
        return new WalletEvent(1, UUID.randomUUID().toString(), type, 10L, "owner",
            "owner@example.com", new BigDecimal("10000"), new BigDecimal("15000"),
            Instant.now().toString(), "<script>alert('unsafe')</script>");
    }
    @ParameterizedTest @ValueSource(strings = {"APPROVED", "REJECTED"})
    void queuesBothFinalResults(String type) throws Exception {
        var inbox = mock(WalletMailInboxRepository.class);
        var event = event(type);
        String payload = mapper.writeValueAsString(event);
        new WalletMailConsumer(mapper, inbox, mock(org.springframework.context.ApplicationEventPublisher.class)).receive(payload);
        verify(inbox).enqueueOnce(eq(event.eventId()), eq(10L), eq(payload), argThat(now -> !now.isAfter(Instant.now()) && now.isAfter(Instant.now().minusSeconds(10))));
    }
    @Test void pendingDoesNotSendAnOutcomeEmail() throws Exception {
        var inbox = mock(WalletMailInboxRepository.class);
        new WalletMailConsumer(mapper, inbox, mock(org.springframework.context.ApplicationEventPublisher.class)).receive(mapper.writeValueAsString(event("CREATED")));
        verifyNoInteractions(inbox);
    }
    @ParameterizedTest @ValueSource(strings = {"APPROVED", "REJECTED"})
    void rendersAndSendsCorrectEmail(String type) throws Exception {
        var sender = mock(JavaMailSender.class);
        var message = new MimeMessage(Session.getInstance(new Properties()));
        when(sender.createMimeMessage()).thenReturn(message);
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/"); resolver.setSuffix(".html");
        resolver.setTemplateMode("HTML"); resolver.setCharacterEncoding("UTF-8");
        var templates = new SpringTemplateEngine(); templates.setTemplateResolver(resolver);
        var event = event(type);
        new WalletSuccessMailer(sender, templates, "sender@example.com", "https://example.com/").send(event);
        verify(sender).send(message);
        assertEquals("owner@example.com", message.getAllRecipients()[0].toString());
        assertTrue(message.getSubject().contains(type.equals("APPROVED") ? "thành công" : "không thành công"));
        String html = message.getContent().toString();
        assertTrue(html.contains("NAP10")); assertTrue(html.contains("https://example.com/wallet"));
        if (type.equals("REJECTED")) {
            assertTrue(html.contains("&lt;script&gt;"));
            assertFalse(html.contains("<script>"));
        }
        assertEquals(event.eventId(), message.getHeader("X-Wallet-Event-Id", null));
    }
    @Test void smtpFailureRemainsPendingForRetry() throws Exception {
        var inbox = mock(WalletMailInboxRepository.class);
        var mailer = mock(WalletSuccessMailer.class);
        var row = new WalletMailInbox();
        row.setEventId(UUID.randomUUID().toString());
        row.setNextAttemptAt(Instant.now().minusSeconds(1));
        row.setPayload(mapper.writeValueAsString(event("REJECTED")));
        when(inbox.lockDue(any(), any())).thenReturn(List.of(row));
        doThrow(new MailSendException("offline")).when(mailer).send(any());
        var transactions = mock(org.springframework.transaction.PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenAnswer(call -> new org.springframework.transaction.support.SimpleTransactionStatus());
        assertTrue(new WalletMailDelivery(inbox, mapper, mailer, transactions).sendNext());
        assertNull(row.getSentAt()); assertEquals(1, row.getAttempts());
        assertTrue(row.getNextAttemptAt().isAfter(Instant.now()));
        verify(inbox).saveAndFlush(row);
        verify(inbox).retryAt(eq(row.getEventId()), eq(1), argThat(time -> time.isAfter(Instant.now())));
        verify(inbox, never()).markSent(any(), anyInt(), any());
    }
    public static class CountingTransport extends jakarta.mail.Transport {
        static final java.util.concurrent.atomic.AtomicInteger connects = new java.util.concurrent.atomic.AtomicInteger();
        static final java.util.concurrent.atomic.AtomicInteger sent = new java.util.concurrent.atomic.AtomicInteger();
        public CountingTransport(Session session, jakarta.mail.URLName name) { super(session, name); }
        @Override protected boolean protocolConnect(String host, int port, String user, String password) { connects.incrementAndGet(); return true; }
        @Override public void sendMessage(jakarta.mail.Message message, jakarta.mail.Address[] to) { sent.incrementAndGet(); }
    }
    @Test void receiptsInOneJobRunShareOneSmtpConnection() throws Exception {
        var session = Session.getInstance(new Properties());
        session.setProvider(new jakarta.mail.Provider(jakarta.mail.Provider.Type.TRANSPORT, "smtp", CountingTransport.class.getName(), "test", "1"));
        var sender = new org.springframework.mail.javamail.JavaMailSenderImpl();
        sender.setSession(session); sender.setHost("localhost");
        var resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/"); resolver.setSuffix(".html"); resolver.setTemplateMode("HTML"); resolver.setCharacterEncoding("UTF-8");
        var templates = new SpringTemplateEngine(); templates.setTemplateResolver(resolver);
        var mailer = new WalletSuccessMailer(sender, templates, "sender@example.com", "https://example.com/");
        CountingTransport.connects.set(0); CountingTransport.sent.set(0);
        try (var batch = mailer.batch()) {
            mailer.send(event("APPROVED")); mailer.send(event("REJECTED")); mailer.send(event("APPROVED"));
        }
        assertEquals(1, CountingTransport.connects.get());
        assertEquals(3, CountingTransport.sent.get());
        mailer.send(event("APPROVED"));
        assertEquals(2, CountingTransport.connects.get(), "outside a job run every mail is sent on its own");
    }
    @Test void oldVersionOnePayloadWithoutNoteIsAccepted() throws Exception {
        var tree = mapper.valueToTree(event("REJECTED"));
        ((com.fasterxml.jackson.databind.node.ObjectNode) tree).remove("reviewNote");
        assertNull(mapper.treeToValue(tree, WalletEvent.class).reviewNote());
    }
}
