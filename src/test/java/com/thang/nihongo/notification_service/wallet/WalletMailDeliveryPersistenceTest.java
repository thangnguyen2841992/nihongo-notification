package com.thang.nihongo.notification_service.wallet;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nihongo.events.WalletEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.mail.MailSendException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = {
        "spring.config.import=", "spring.datasource.url=jdbc:h2:mem:mail_leases;MODE=MySQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=3000",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.properties.hibernate.jdbc.time_zone=UTC",
        "spring.jpa.show-sql=false", "spring.cloud.discovery.enabled=false", "eureka.client.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = WalletMailDeliveryPersistenceTest.Config.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WalletMailDeliveryPersistenceTest {
    @TestConfiguration
    @EntityScan(basePackageClasses = WalletMailInbox.class)
    @EnableJpaRepositories(basePackageClasses = WalletMailInboxRepository.class)
    @Import(WalletMailDelivery.class)
    static class Config { @Bean ObjectMapper objectMapper() { return new ObjectMapper(); } }

    @Autowired WalletMailDelivery delivery;
    @Autowired WalletMailInboxRepository inbox;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired ObjectMapper mapper;
    @MockitoBean WalletSuccessMailer mailer;

    @BeforeEach void clean() { inbox.deleteAll(); }

    WalletEvent enqueue(long deposit) throws Exception {
        return enqueue(deposit, Instant.now().minusSeconds(10));
    }

    WalletEvent enqueue(long deposit, Instant receivedAt) throws Exception {
        var event = new WalletEvent(1, UUID.randomUUID().toString(), "APPROVED", deposit, "owner",
                "owner@example.com", new BigDecimal("10000"), new BigDecimal("15000"), Instant.now().toString(), null);
        String payload = mapper.writeValueAsString(event);
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                inbox.enqueueOnce(event.eventId(), deposit, payload, receivedAt));
        return event;
    }

    @Test void slowSmtpDoesNotHoldDatabaseTransactionOrBlockAnotherReceipt() throws Exception {
        // Equal clock ticks would otherwise order the two receipts by their random UUIDs.
        var first = enqueue(1, Instant.now().minusSeconds(20));
        var second = enqueue(2);
        var sending = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        doAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            if (((WalletEvent) call.getArgument(0)).eventId().equals(first.eventId())) {
                sending.countDown();
                assertTrue(finish.await(10, TimeUnit.SECONDS));
            }
            return null;
        }).when(mailer).send(any());
        var pool = Executors.newFixedThreadPool(2);
        try {
            var worker = pool.submit(delivery::sendNext);
            assertTrue(sending.await(5, TimeUnit.SECONDS));
            var claim = inbox.findById(first.eventId()).orElseThrow();
            assertEquals(1, claim.getAttempts());
            assertTrue(claim.getNextAttemptAt().isAfter(Instant.now()));
            assertTrue(pool.submit(delivery::sendNext).get(3, TimeUnit.SECONDS));
            assertNotNull(inbox.findById(second.eventId()).orElseThrow().getSentAt());
            assertFalse(delivery.sendNext(), "An unexpired claim must not be sent again");
            finish.countDown();
            assertTrue(worker.get(5, TimeUnit.SECONDS));
            verify(mailer, times(1)).send(first);
            verify(mailer, times(1)).send(second);
        } finally { finish.countDown(); pool.shutdownNow(); }
    }

    @Test void expiredClaimCanBeRecoveredAndOldWorkerCannotChangeNewerResult() throws Exception {
        var event = enqueue(3);
        var transaction = new TransactionTemplate(transactionManager);
        transaction.executeWithoutResult(status -> {
            var row = inbox.findById(event.eventId()).orElseThrow();
            row.setAttempts(1);
            row.setNextAttemptAt(Instant.now().minusSeconds(1));
            inbox.saveAndFlush(row);
        });
        assertTrue(delivery.sendNext());
        var sent = inbox.findById(event.eventId()).orElseThrow();
        assertEquals(2, sent.getAttempts());
        assertNotNull(sent.getSentAt());
        int staleSuccess = transaction.execute(status -> inbox.markSent(event.eventId(), 1, Instant.now()));
        int staleRetry = transaction.execute(status -> inbox.retryAt(event.eventId(), 1, Instant.now()));
        assertEquals(0, staleSuccess);
        assertEquals(0, staleRetry);
        assertEquals(sent.getSentAt(), inbox.findById(event.eventId()).orElseThrow().getSentAt());
        assertFalse(delivery.sendNext());
    }

    @Test void smtpFailureLeavesDurableBackoffAndDoesNotMarkSent() throws Exception {
        var event = enqueue(4);
        doThrow(new MailSendException("offline")).when(mailer).send(any());
        assertTrue(delivery.sendNext());
        var row = inbox.findById(event.eventId()).orElseThrow();
        assertNull(row.getSentAt());
        assertEquals(1, row.getAttempts());
        assertTrue(row.getNextAttemptAt().isAfter(Instant.now()));
        assertFalse(delivery.sendNext());
    }
}
