package com.fashionshop.fashion_shop.kafka.consumer;

import com.fashionshop.fashion_shop.document.CustomerDocument;
import com.fashionshop.fashion_shop.entity.Customer;
import com.fashionshop.fashion_shop.event.CustomerSyncMessage;
import com.fashionshop.fashion_shop.event.SyncAction;
import com.fashionshop.fashion_shop.repository.CustomerElasticsearchRepository;
import com.fashionshop.fashion_shop.repository.CustomerRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
public class CustomerSyncConsumer {

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CustomerElasticsearchRepository customerElasticsearchRepository;

    @KafkaListener(
            topics = "${app.kafka.topics.customer-sync:customer-sync-topic}",
            groupId = "${spring.kafka.consumer.group-id:fashion-shop-es-sync-group}"
    )
    @Transactional(readOnly = true)
    public void consumeCustomerSync(CustomerSyncMessage message) {
        log.info("Kafka Consumer: Nhận message đồng bộ Customer ID={}, Action={}",
                message.getCustomerId(), message.getAction());

        try {
            Long customerId = message.getCustomerId();
            SyncAction action = message.getAction();

            if (action == SyncAction.DELETE) {
                customerElasticsearchRepository.deleteById(customerId);
                log.info("Kafka Consumer: Đã xóa Customer ID={} khỏi Elasticsearch", customerId);
                return;
            }

            Customer customer = customerRepository.findById(customerId).orElse(null);
            if (customer == null) {
                log.warn("Kafka Consumer: Không tìm thấy Customer ID={} trong MySQL. Tiến hành xóa khỏi ES nếu tồn tại.", customerId);
                customerElasticsearchRepository.deleteById(customerId);
                return;
            }

            CustomerDocument document = buildCustomerDocument(customer);
            customerElasticsearchRepository.save(document);
            log.info("Kafka Consumer: Đồng bộ thành công Customer ID={} ('{}') sang Elasticsearch",
                    customerId, customer.getFullName());

        } catch (Exception e) {
            log.error("Kafka Consumer: Lỗi khi xử lý đồng bộ Customer ID={}: {}",
                    message.getCustomerId(), e.getMessage(), e);
            throw e; // Ném exception để Kafka retry thông qua ErrorHandler
        }
    }

    private CustomerDocument buildCustomerDocument(Customer customer) {
        return CustomerDocument.builder()
                .id(customer.getId())
                .fullName(customer.getFullName())
                .phone(customer.getPhone())
                .tierId(customer.getTier() != null ? customer.getTier().getId() : null)
                .tierName(customer.getTier() != null ? customer.getTier().getTierName() : null)
                .totalSpent(customer.getTotalSpent() != null ? customer.getTotalSpent().doubleValue() : 0.0)
                .currentPoints(customer.getCurrentPoints())
                .isActive(true)
                .build();
    }
}
