package com.thang.nihongo.notification_service.service;

import jakarta.mail.SendFailedException;
import jakarta.mail.internet.InternetAddress;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.listener.ListenerExecutionFailedException;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.mail.MailSendException;
import org.springframework.util.backoff.BackOffExecution;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class ActivationRetryPolicyTest {
    @Test void mailsThatCanNeverBeSentAreParkedInsteadOfBlockingThePartition() throws Exception {
        assertTrue(ActivationKafkaConfig.permanent(new DeserializationException("bad json", new byte[0], false, new RuntimeException())));
        assertTrue(ActivationKafkaConfig.permanent(new ListenerExecutionFailedException("listener", new NullPointerException("recoveryId"))));
        var rejected = new SendFailedException("550 no such user", null, new InternetAddress[0], new InternetAddress[0],
                new InternetAddress[]{new InternetAddress("missing@example.com")});
        assertTrue(ActivationKafkaConfig.permanent(new MailSendException(Map.<Object, Exception>of(new Object(), rejected))));
    }

    @Test void outagesAndThrottlingKeepTheMailWithGrowingDelays() {
        assertFalse(ActivationKafkaConfig.permanent(new MailSendException("Mail server connection failed", new java.net.ConnectException())));
        var quota = new SendFailedException("550 5.4.5 Daily user sending limit exceeded");
        assertFalse(ActivationKafkaConfig.permanent(new ListenerExecutionFailedException("listener",
                new MailSendException(Map.<Object, Exception>of(new Object(), quota)))));
        BackOffExecution delays = ActivationKafkaConfig.transientBackOff().start();
        assertEquals(5000, delays.nextBackOff());
        assertEquals(10000, delays.nextBackOff());
        long last = 0;
        for (int i = 0; i < 50; i++) last = delays.nextBackOff();
        assertEquals(ActivationKafkaConfig.MAX_RETRY_INTERVAL_MS, last, "never gives up, never exceeds the poll interval");
    }
}
