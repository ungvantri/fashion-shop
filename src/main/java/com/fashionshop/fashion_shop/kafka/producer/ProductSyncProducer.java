package com.fashionshop.fashion_shop.kafka.producer;

import com.fashionshop.fashion_shop.event.ProductSyncMessage;
import com.fashionshop.fashion_shop.event.SyncAction;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class ProductSyncProducer {

    @Autowired
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Value("${app.kafka.topics.product-sync:product-sync-topic}")
    private String productSyncTopic;

    public void sendProductSync(Long productId, SyncAction action, Boolean isActive) {
        ProductSyncMessage message = ProductSyncMessage.builder()
                .productId(productId)
                .action(action)
                .isActive(isActive)
                .timestamp(System.currentTimeMillis())
                .build();

        String key = String.valueOf(productId);
        log.info("Kafka Producer: Gửi ProductSyncMessage lên topic={} với key={}, action={}",
                productSyncTopic, key, action);

        kafkaTemplate.send(productSyncTopic, key, message)
                .whenComplete((result, ex) -> {
                    if (ex != null) {
                        log.error("Kafka Producer: Gửi thất bại Product ID={} lên topic {}: {}",
                                productId, productSyncTopic, ex.getMessage());
                    } else {
                        log.debug("Kafka Producer: Gửi thành công Product ID={} tại offset={}",
                                productId, result.getRecordMetadata().offset());
                    }
                });
    }
}
