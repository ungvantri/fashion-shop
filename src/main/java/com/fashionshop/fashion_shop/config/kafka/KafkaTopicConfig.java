package com.fashionshop.fashion_shop.config.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicConfig {

    @Value("${app.kafka.topics.product-sync:product-sync-topic}")
    private String productSyncTopic;

    @Value("${app.kafka.topics.customer-sync:customer-sync-topic}")
    private String customerSyncTopic;

    @Bean
    public NewTopic productSyncTopic() {
        return TopicBuilder.name(productSyncTopic)
                .partitions(3)
                .replicas(1)
                .build();
    }

    @Bean
    public NewTopic customerSyncTopic() {
        return TopicBuilder.name(customerSyncTopic)
                .partitions(3)
                .replicas(1)
                .build();
    }
}
