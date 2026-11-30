package com.fashionshop.fashion_shop.config;

import com.fashionshop.fashion_shop.document.CustomerDocument;
import com.fashionshop.fashion_shop.document.ProductDocument;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class ElasticsearchIndexInitializer implements ApplicationRunner {

    @Autowired
    private ElasticsearchOperations elasticsearchOperations;

    @Override
    public void run(ApplicationArguments args) {
        initIndex(ProductDocument.class, "products");
        initIndex(CustomerDocument.class, "customers");
    }

    private <T> void initIndex(Class<T> clazz, String indexName) {
        try {
            IndexOperations indexOps = elasticsearchOperations.indexOps(clazz);
            if (!indexOps.exists()) {
                log.info("Index '{}' chưa tồn tại. Bắt đầu tạo index kèm settings và mapping...", indexName);
                indexOps.createWithMapping();
                log.info("Khởi tạo index '{}' thành công!", indexName);
            } else {
                log.info("Index '{}' đã tồn tại trong Elasticsearch.", indexName);
            }
        } catch (Exception e) {
            log.warn("Không thể kiểm tra/khởi tạo index '{}' trong Elasticsearch: {}. (Hệ thống vẫn hoạt động với fallback MySQL)",
                    indexName, e.getMessage());
        }
    }
}
