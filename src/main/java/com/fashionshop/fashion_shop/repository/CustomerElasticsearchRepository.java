package com.fashionshop.fashion_shop.repository;

import com.fashionshop.fashion_shop.document.CustomerDocument;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CustomerElasticsearchRepository extends ElasticsearchRepository<CustomerDocument, Long> {
}
