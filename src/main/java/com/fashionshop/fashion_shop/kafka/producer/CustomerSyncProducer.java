package com.fashionshop.fashion_shop.kafka.producer;

import com.fashionshop.fashion_shop.event.CustomerSyncMessage;
import com.fashionshop.fashion_shop.event.SyncAction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class CustomerSyncProducer {

    @Autowired
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${app.kafka.topics.customer-sync:customer-sync-topic}")
    private String customerSyncTopic;

    public void sendCustomerSync(Long customerId, SyncAction action) {
        CustomerSyncMessage message = CustomerSyncMessage.builder()
                .customerId(customerId)
                .action(action)
                .timestamp(System.currentTimeMillis())
                .build();

        String key = String.valueOf(customerId);
        log.info("Kafka Producer: Gửi CustomerSyncMessage lên topic={} với key={}, action={}",
                customerSyncTopic, key, action);

        kafkaTemplate.send(customerSyncTopic, key, message)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Kafka Producer: Gửi thất bại Customer ID={} lên topic {}: {}",
                                customerId, customerSyncTopic, ex.getMessage());
                    } else {
                        log.debug("Kafka Producer: Gửi thành công Customer ID={} tại offset={}",
                                customerId, result.getRecordMetadata().offset());
                    }
                });
    }
}
