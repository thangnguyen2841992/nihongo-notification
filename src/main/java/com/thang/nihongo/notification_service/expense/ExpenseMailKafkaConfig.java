package com.thang.nihongo.notification_service.expense;

import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.*;
import org.springframework.util.backoff.FixedBackOff;
import java.util.HashMap;
import java.util.Map;

/** Same error policy as the wallet mail listener: bad contracts go to the DLT, outages retry forever. */
@Configuration
public class ExpenseMailKafkaConfig {
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> expenseMailKafkaFactory(KafkaProperties properties,
            @Qualifier("walletMailDltTemplate") KafkaTemplate<String, String> template,
            @Value("${expense.events.topic:expense.events.v1}") String topic) {
        Map<String, Object> config = new HashMap<>(properties.buildConsumerProperties());
        config.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        config.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        config.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(new DefaultKafkaConsumerFactory<>(config));
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        var recoverer = new DeadLetterPublishingRecoverer(template, (record, error) -> new TopicPartition(topic + ".email.DLT", record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(2000, 4));
        handler.setBackOffFunction((record, error) -> {
            Throwable cause = error;
            while (cause.getCause() != null) cause = cause.getCause();
            return cause instanceof IllegalArgumentException || cause instanceof com.fasterxml.jackson.core.JsonProcessingException
                    ? new FixedBackOff(2000, 4) : new FixedBackOff(5000, FixedBackOff.UNLIMITED_ATTEMPTS);
        });
        factory.setCommonErrorHandler(handler);
        return factory;
    }

    @Bean
    public NewTopic expenseMailDlt(@Value("${expense.events.topic:expense.events.v1}") String topic,
                                   @Value("${expense.events.partitions:3}") int partitions,
                                   @Value("${expense.events.replicas:1}") int replicas) {
        return TopicBuilder.name(topic + ".email.DLT").partitions(partitions).replicas(replicas).build();
    }
}
