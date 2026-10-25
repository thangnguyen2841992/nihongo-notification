package com.thang.nihongo.notification_service.service;

import com.thang.nihongo.notification_service.model.MessageResponseUser;
import jakarta.mail.SendFailedException;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.DelegatingByTypeSerializer;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.util.backoff.BackOff;
import org.springframework.util.backoff.ExponentialBackOff;
import org.springframework.util.backoff.FixedBackOff;
import java.util.HashMap;
import java.util.Map;

/**
 * Activation and password-reset mails. A record that can never be sent (malformed contract, missing link data, a
 * recipient the mail server rejects) is retried briefly and then parked on {@link #DLT}, so it no longer blocks every
 * mail queued behind it on the partition. Everything else (SMTP down, Gmail throttling, template/config problems)
 * stays on the source partition and is retried with a growing delay instead of every 5 seconds.
 */
@Configuration
public class ActivationKafkaConfig {
    public static final String TOPIC = "send-email-active-response";
    public static final String DLT = TOPIC + ".DLT";
    /** Kept below the consumer's max.poll.interval.ms (5 min): the back-off sleep runs on the consumer thread. */
    static final long MAX_RETRY_INTERVAL_MS = 240_000;

    @Bean
    public KafkaTemplate<String, Object> activationDltTemplate(KafkaProperties properties) {
        Map<String, Object> config = new HashMap<>(properties.buildProducerProperties());
        config.put(ProducerConfig.ACKS_CONFIG, "all");
        // A record that failed deserialization is republished as its original bytes; a parsed one as JSON.
        var values = new DelegatingByTypeSerializer(Map.of(byte[].class, new ByteArraySerializer(),
                MessageResponseUser.class, new JsonSerializer<MessageResponseUser>().noTypeInfo()), true);
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<String, Object>(config, new StringSerializer(), values));
    }

    @Bean
    public NewTopic activationMailDlt(@Value("${activation.mail.dlt-partitions:2}") int partitions,
                                      @Value("${activation.mail.dlt-replicas:1}") int replicas) {
        return TopicBuilder.name(DLT).partitions(partitions).replicas(replicas).build();
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, MessageResponseUser> activationKafkaFactory(KafkaProperties properties,
            @Qualifier("activationDltTemplate") KafkaTemplate<String, Object> dltTemplate) {
        var config = new HashMap<>(properties.buildConsumerProperties());
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        // Ignore producer Java type headers: the consumer owns the activation contract.
        var valueDeserializer = new ErrorHandlingDeserializer<>(new JsonDeserializer<>(MessageResponseUser.class, false));
        var factory = new ConcurrentKafkaListenerContainerFactory<String, MessageResponseUser>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(config, new StringDeserializer(), valueDeserializer));
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        var recoverer = new DeadLetterPublishingRecoverer(dltTemplate, (record, error) -> new TopicPartition(DLT, -1));
        recoverer.setFailIfSendResultIsError(true);
        var handler = new DefaultErrorHandler(recoverer, transientBackOff());
        // Classification happens in the back-off function, so every exception type reaches it.
        handler.setClassifications(Map.of(), true);
        handler.setBackOffFunction((record, error) -> permanent(error) ? new FixedBackOff(2000, 2) : transientBackOff());
        factory.setCommonErrorHandler(handler);
        return factory;
    }

    static BackOff transientBackOff() {
        var backOff = new ExponentialBackOff(5000, 2.0);
        backOff.setMaxInterval(MAX_RETRY_INTERVAL_MS);
        backOff.setMaxElapsedTime(Long.MAX_VALUE);
        return backOff;
    }

    /** True for failures that the same record will hit again however long it waits. */
    static boolean permanent(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof DeserializationException || cause instanceof IllegalArgumentException
                    || cause instanceof NullPointerException || cause instanceof ClassCastException
                    || cause instanceof com.fasterxml.jackson.core.JsonProcessingException
                    || cause instanceof org.springframework.messaging.converter.MessageConversionException
                    || cause instanceof MailParseException || cause instanceof MailPreparationException
                    || cause instanceof jakarta.mail.internet.AddressException) return true;
            if (cause instanceof SendFailedException failed && rejectedRecipient(failed)) return true;
            if (cause instanceof MailSendException send)
                for (Exception nested : send.getMessageExceptions()) if (permanent(nested)) return true;
        }
        return false;
    }

    // The server refused the address itself (RCPT TO). Quota/throttling errors carry no invalid addresses.
    private static boolean rejectedRecipient(SendFailedException failed) {
        return failed.getInvalidAddresses() != null && failed.getInvalidAddresses().length > 0;
    }
}
