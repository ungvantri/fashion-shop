package com.fashionshop.fashion_shop.service.impl;

import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import com.fashionshop.fashion_shop.document.CustomerDocument;
import com.fashionshop.fashion_shop.dto.request.CustomerRequest;
import com.fashionshop.fashion_shop.dto.response.CustomerResponse;
import com.fashionshop.fashion_shop.dto.response.PageResponse;
import com.fashionshop.fashion_shop.entity.Customer;
import com.fashionshop.fashion_shop.entity.CustomerTier;
import com.fashionshop.fashion_shop.exception.ConflictException;
import com.fashionshop.fashion_shop.exception.ResourceNotFoundException;
import com.fashionshop.fashion_shop.mapper.CustomerMapper;
import com.fashionshop.fashion_shop.repository.CustomerElasticsearchRepository;
import com.fashionshop.fashion_shop.repository.CustomerRepository;
import com.fashionshop.fashion_shop.repository.CustomerTierRepository;
import com.fashionshop.fashion_shop.service.CustomerService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Slf4j
@Service
public class CustomerServiceImpl implements CustomerService {

    @Autowired
    private CustomerRepository customerRepository;

    @Autowired
    private CustomerTierRepository customerTierRepository;

    @Autowired
    private CustomerMapper customerMapper;

    @Autowired
    private ElasticsearchOperations elasticsearchOperations;

    @Autowired
    private CustomerElasticsearchRepository customerElasticsearchRepository;

    @Override
    public PageResponse<CustomerResponse> getCustomers(String search, Long tierId, Integer page, Integer size) {
        int pageIndex = (page != null && page > 0) ? page - 1 : 0;
        int pageSize = (size != null && size > 0) ? size : 20;
        Pageable pageable = PageRequest.of(pageIndex, pageSize, Sort.by("id").descending());

        boolean hasSearch = (search != null && !search.isBlank());
        boolean hasTierFilter = (tierId != null);

        // Nếu có search keyword → dùng Elasticsearch với fuzzy + vietnamese analyzer
        if (hasSearch || hasTierFilter) {
            try {
                return searchCustomersFromElasticsearch(search, tierId, pageIndex, pageSize, pageable);
            } catch (Exception e) {
                log.warn("Elasticsearch không khả dụng ({}). Fallback về MySQL.", e.getMessage());
            }
        }

        // Fallback về MySQL
        String cleanSearch = hasSearch ? search.trim() : null;
        Page<Customer> pageData = customerRepository.findCustomers(cleanSearch, tierId, pageable);
        return buildPageResponse(customerMapper.toListDto(pageData.getContent()),
                pageData.getNumber() + 1, pageData.getSize(),
                pageData.getTotalElements(), pageData.getTotalPages(),
                pageData.hasNext(), pageData.hasPrevious());
    }

    private PageResponse<CustomerResponse> searchCustomersFromElasticsearch(
            String search, Long tierId, int pageIndex, int pageSize, Pageable pageable) {

        BoolQuery.Builder boolQuery = new BoolQuery.Builder();

        // Filter theo tierId nếu có
        if (tierId != null) {
            boolQuery.filter(f -> f.term(t -> t.field("tierId").value(tierId)));
        }

        // Fuzzy multi-match trên fullName và phone với vietnamese analyzer
        if (search != null && !search.isBlank()) {
            String cleanSearch = search.trim();
            boolQuery.must(m -> m.multiMatch(mm -> mm
                    .query(cleanSearch)
                    .fields("fullName^2", "phone", "email")
                    .fuzziness("AUTO")
            ));
        }

        NativeQuery nativeQuery = NativeQuery.builder()
                .withQuery(Query.of(q -> q.bool(boolQuery.build())))
                .withPageable(pageable)
                .build();

        SearchHits<CustomerDocument> searchHits = elasticsearchOperations.search(nativeQuery, CustomerDocument.class);

        List<CustomerResponse> items = searchHits.getSearchHits().stream()
                .map(SearchHit::getContent)
                .map(this::toCustomerResponse)
                .toList();

        long totalHits = searchHits.getTotalHits();
        int totalPages = (int) Math.ceil((double) totalHits / pageSize);

        return buildPageResponse(items, pageIndex + 1, pageSize, totalHits, totalPages,
                pageIndex + 1 < totalPages, pageIndex > 0);
    }

    @Override
    @Cacheable(value = "customers", key = "'phone:' + #phone")
    public CustomerResponse getCustomerByPhone(String phone) {
        Customer customer = customerRepository.findByPhone(phone)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng với số điện thoại: " + phone));
        return customerMapper.toDto(customer);
    }

    @Override
    @Transactional
    @CacheEvict(value = "customers", key = "'phone:' + #request.phone")
    public CustomerResponse createCustomer(CustomerRequest request) {
        if (customerRepository.existsByPhone(request.getPhone())) {
            throw new ConflictException("Số điện thoại đã được đăng ký: " + request.getPhone());
        }

        CustomerTier tier;
        if (request.getTierId() != null) {
            tier = customerTierRepository.findById(request.getTierId())
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy hạng thành viên với ID: " + request.getTierId()));
        } else {
            tier = customerTierRepository.findFirstByOrderByMinSpentAsc()
                    .orElseThrow(() -> new ResourceNotFoundException("Hệ thống chưa cấu hình hạng thành viên"));
        }

        Customer customer = customerMapper.toEntity(request);
        customer.setTier(tier);
        customer.setTotalSpent(BigDecimal.ZERO);
        customer.setCurrentPoints(0);

        Customer saved = customerRepository.save(customer);

        // Đồng bộ sang Elasticsearch
        try {
            customerElasticsearchRepository.save(buildCustomerDocument(saved));
        } catch (Exception e) {
            log.warn("Không thể index Customer ID={} vào Elasticsearch: {}", saved.getId(), e.getMessage());
        }

        return customerMapper.toDto(saved);
    }

    // ─── Helper Methods ────────────────────────────────────────────────────────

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

    private CustomerResponse toCustomerResponse(CustomerDocument doc) {
        return CustomerResponse.builder()
                .id(doc.getId())
                .fullName(doc.getFullName())
                .phone(doc.getPhone())
                .tierId(doc.getTierId())
                .tierName(doc.getTierName())
                .totalSpent(doc.getTotalSpent() != null ? BigDecimal.valueOf(doc.getTotalSpent()) : BigDecimal.ZERO)
                .currentPoints(doc.getCurrentPoints())
                .build();
    }

    private <T> PageResponse<T> buildPageResponse(List<T> items, int currentPage, int pageSize,
                                                   long totalItems, int totalPages,
                                                   boolean hasNext, boolean hasPrevious) {
        return PageResponse.<T>builder()
                .items(items)
                .currentPage(currentPage)
                .pageSize(pageSize)
                .totalItems(totalItems)
                .totalPages(totalPages)
                .hasNext(hasNext)
                .hasPrevious(hasPrevious)
                .build();
    }
}
