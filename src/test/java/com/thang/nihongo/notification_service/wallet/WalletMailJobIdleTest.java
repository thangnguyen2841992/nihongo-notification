package com.thang.nihongo.notification_service.wallet;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.mockito.Mockito.*;

class WalletMailJobIdleTest {
    @Test void emptyInboxSleepsUntilTheNextRetryOrANewEvent() {
        var delivery = mock(WalletMailDelivery.class);
        var inbox = mock(WalletMailInboxRepository.class);
        when(delivery.sendNext()).thenReturn(false);
        when(inbox.nextAttemptAt()).thenReturn(Instant.now().plusSeconds(20));
        var job = new WalletMailJob(delivery, inbox);
        job.run(); job.run(); job.run();
        verify(delivery, times(1)).sendNext();
        job.queued(new WalletMailConsumer.Queued());
        job.run();
        verify(delivery, times(2)).sendNext();
    }
}
