package com.fashionshop.fashion_shop.kafka.listener;

import com.fashionshop.fashion_shop.event.CustomerSyncDomainEvent;
import com.fashionshop.fashion_shop.event.ProductSyncDomainEvent;
import com.fashionshop.fashion_shop.kafka.producer.CustomerSyncProducer;
import com.fashionshop.fashion_shop.kafka.producer.ProductSyncProducer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
public class SyncDomainEventListener {

    @Autowired
    private ProductSyncProducer productSyncProducer;

    @Autowired
    private CustomerSyncProducer customerSyncProducer;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleProductSyncEvent(ProductSyncDomainEvent event) {
        log.info("Transaction đã commit thành công. Bắn event lên Kafka cho Product ID={}, Action={}",
                event.getProductId(), event.getAction());
        productSyncProducer.sendProductSync(event.getProductId(), event.getAction(), event.getIsActive());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void handleCustomerSyncEvent(CustomerSyncDomainEvent event) {
        log.info("Transaction đã commit thành công. Bắn event lên Kafka cho Customer ID={}, Action={}",
                event.getCustomerId(), event.getAction());
        customerSyncProducer.sendCustomerSync(event.getCustomerId(), event.getAction());
    }
}
