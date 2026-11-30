package com.fashionshop.fashion_shop.kafka.consumer;

import com.fashionshop.fashion_shop.document.ProductDocument;
import com.fashionshop.fashion_shop.entity.Product;
import com.fashionshop.fashion_shop.entity.ProductVariant;
import com.fashionshop.fashion_shop.event.ProductSyncMessage;
import com.fashionshop.fashion_shop.event.SyncAction;
import com.fashionshop.fashion_shop.repository.ProductElasticsearchRepository;
import com.fashionshop.fashion_shop.repository.ProductRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ProductSyncConsumer {

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ProductElasticsearchRepository productElasticsearchRepository;

    @KafkaListener(
            topics = "${app.kafka.topics.product-sync:product-sync-topic}",
            groupId = "${spring.kafka.consumer.group-id:fashion-shop-es-sync-group}"
    )
    @Transactional(readOnly = true)
    public void consumeProductSync(ProductSyncMessage message) {
        log.info("Kafka Consumer: Nhận message đồng bộ Product ID={}, Action={}",
                message.getProductId(), message.getAction());

        try {
            Long productId = message.getProductId();
            SyncAction action = message.getAction();

            if (action == SyncAction.DELETE) {
                productElasticsearchRepository.deleteById(productId);
                log.info("Kafka Consumer: Đã xóa Product ID={} khỏi Elasticsearch", productId);
                return;
            }

            if (action == SyncAction.STATUS_CHANGE && message.getIsActive() != null) {
                var docOpt = productElasticsearchRepository.findById(productId);
                if (docOpt.isPresent()) {
                    ProductDocument doc = docOpt.get();
                    doc.setIsActive(message.getIsActive());
                    productElasticsearchRepository.save(doc);
                    log.info("Kafka Consumer: Đã cập nhật nhanh trạng thái isActive={} cho Product ID={} trong ES",
                            message.getIsActive(), productId);
                    return;
                }
            }

            // Với CREATE, UPDATE hoặc khi doc chưa có trong ES
            Product product = productRepository.findById(productId).orElse(null);
            if (product == null) {
                log.warn("Kafka Consumer: Không tìm thấy Product ID={} trong MySQL. Tiến hành xóa khỏi ES nếu tồn tại.", productId);
                productElasticsearchRepository.deleteById(productId);
                return;
            }

            ProductDocument document = buildProductDocument(product);
            productElasticsearchRepository.save(document);
            log.info("Kafka Consumer: Đồng bộ thành công Product ID={} ('{}') sang Elasticsearch",
                    productId, product.getName());

        } catch (Exception e) {
            log.error("Kafka Consumer: Lỗi khi xử lý đồng bộ Product ID={}: {}",
                    message.getProductId(), e.getMessage(), e);
            throw e; // Ném exception để Kafka retry thông qua ErrorHandler
        }
    }

    private ProductDocument buildProductDocument(Product product) {
        List<ProductVariant> variants = product.getVariants() != null ? product.getVariants() : List.of();

        Set<String> colors = variants.stream()
                .map(ProductVariant::getColor)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<String> sizes = variants.stream()
                .map(ProductVariant::getSize)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        BigDecimal minPrice = variants.stream()
                .map(ProductVariant::getRetailPrice)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(BigDecimal.ZERO);

        BigDecimal maxPrice = variants.stream()
                .map(ProductVariant::getRetailPrice)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(BigDecimal.ZERO);

        List<ProductDocument.VariantDocument> variantDocs = variants.stream()
                .map(v -> ProductDocument.VariantDocument.builder()
                        .id(v.getId())
                        .sku(v.getSku())
                        .barcode(v.getBarcode())
                        .size(v.getSize())
                        .color(v.getColor())
                        .costPrice(v.getCostPrice())
                        .retailPrice(v.getRetailPrice())
                        .imageUrl(v.getImageUrl())
                        .build())
                .toList();

        return ProductDocument.builder()
                .id(product.getId())
                .code(product.getCode())
                .name(product.getName())
                .season(product.getSeason())
                .isActive(product.getIsActive())
                .description(product.getDescription())
                .categoryId(product.getCategory() != null ? product.getCategory().getId() : null)
                .categoryName(product.getCategory() != null ? product.getCategory().getName() : null)
                .brandId(product.getBrand() != null ? product.getBrand().getId() : null)
                .brandName(product.getBrand() != null ? product.getBrand().getName() : null)
                .colors(colors)
                .sizes(sizes)
                .minPrice(minPrice)
                .maxPrice(maxPrice)
                .variants(variantDocs)
                .build();
    }
}
