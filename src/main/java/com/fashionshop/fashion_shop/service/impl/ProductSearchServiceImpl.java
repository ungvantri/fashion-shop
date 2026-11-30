package com.fashionshop.fashion_shop.service.impl;

import co.elastic.clients.elasticsearch._types.query_dsl.BoolQuery;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import com.fashionshop.fashion_shop.document.ProductDocument;
import com.fashionshop.fashion_shop.dto.response.PageResponse;
import com.fashionshop.fashion_shop.dto.response.ProductResponse;
import com.fashionshop.fashion_shop.dto.response.ProductVariantResponse;
import com.fashionshop.fashion_shop.entity.Product;
import com.fashionshop.fashion_shop.mapper.ProductMapper;
import com.fashionshop.fashion_shop.repository.ProductRepository;
import com.fashionshop.fashion_shop.service.ProductSearchService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

@Slf4j
@Service
public class ProductSearchServiceImpl implements ProductSearchService {

    @Autowired
    private ElasticsearchOperations elasticsearchOperations;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ProductMapper productMapper;

    @Override
    public PageResponse<ProductResponse> searchProducts(
            String keyword,
            Long categoryId,
            Long brandId,
            String color,
            String size,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            int pageIndex,
            Integer pageSize
    ) {
        int validPageSize = (pageSize != null && pageSize > 0) ? pageSize : 20;
        int validPageIndex = Math.max(0, pageIndex);
        boolean hasKeyword = (keyword != null && !keyword.isBlank());

        // Nếu có keyword thì ưu tiên độ liên quan (_score) rồi mới đến id, nếu không có keyword thì sort theo id giảm dần
        Pageable esPageable = hasKeyword
                ? PageRequest.of(validPageIndex, validPageSize, Sort.by(Sort.Order.desc("_score"), Sort.Order.desc("id")))
                : PageRequest.of(validPageIndex, validPageSize, Sort.by("id").descending());
        Pageable dbPageable = PageRequest.of(validPageIndex, validPageSize, Sort.by("id").descending());

        try {
            BoolQuery.Builder boolQuery = new BoolQuery.Builder();

            // Luôn lọc các sản phẩm đang được kích hoạt (isActive = true)
            boolQuery.filter(f -> f.term(t -> t.field("isActive").value(true)));

            // 1. Tìm kiếm Full-Text mờ (Fuzzy Search) trên Tên, Mã sản phẩm, Mô tả
            if (hasKeyword) {
                String cleanKeyword = keyword.trim();
                boolQuery.must(m -> m.multiMatch(mm -> mm
                        .query(cleanKeyword)
                        .fields("name^3", "code^2", "description")
                        .fuzziness("AUTO")
                ));
            }

            // 2. Lọc chính xác theo Danh mục (categoryId)
            if (categoryId != null) {
                boolQuery.filter(f -> f.term(t -> t.field("categoryId").value(categoryId)));
            }

            // 3. Lọc chính xác theo Thương hiệu (brandId)
            if (brandId != null) {
                boolQuery.filter(f -> f.term(t -> t.field("brandId").value(brandId)));
            }

            // 4. Lọc theo Màu sắc của biến thể (colors)
            if (color != null && !color.isBlank()) {
                boolQuery.filter(f -> f.term(t -> t.field("colors").value(color.trim())));
            }

            // 5. Lọc theo Kích cỡ của biến thể (sizes)
            if (size != null && !size.isBlank()) {
                boolQuery.filter(f -> f.term(t -> t.field("sizes").value(size.trim())));
            }

            // 6. Lọc theo Khoảng giá bán giao nhau giữa [minPrice, maxPrice] của sản phẩm và khoảng tìm kiếm
            if (minPrice != null && maxPrice != null) {
                final double minVal = minPrice.doubleValue();
                final double maxVal = maxPrice.doubleValue();
                boolQuery.filter(f -> f.range(r -> r.number(n -> n.field("minPrice").lte(maxVal))));
                boolQuery.filter(f -> f.range(r -> r.number(n -> n.field("maxPrice").gte(minVal))));
            } else if (minPrice != null) {
                final double minVal = minPrice.doubleValue();
                boolQuery.filter(f -> f.range(r -> r.number(n -> n.field("maxPrice").gte(minVal))));
            } else if (maxPrice != null) {
                final double maxVal = maxPrice.doubleValue();
                boolQuery.filter(f -> f.range(r -> r.number(n -> n.field("minPrice").lte(maxVal))));
            }

            NativeQuery nativeQuery = NativeQuery.builder()
                    .withQuery(Query.of(q -> q.bool(boolQuery.build())))
                    .withPageable(esPageable)
                    .build();

            SearchHits<ProductDocument> searchHits = elasticsearchOperations.search(nativeQuery, ProductDocument.class);

            List<ProductResponse> items = searchHits.getSearchHits().stream()
                    .map(SearchHit::getContent)
                    .map(this::toProductResponse)
                    .toList();

            long totalHits = searchHits.getTotalHits();
            int totalPages = (int) Math.ceil((double) totalHits / validPageSize);

            return PageResponse.<ProductResponse>builder()
                    .items(items)
                    .currentPage(validPageIndex + 1)
                    .pageSize(validPageSize)
                    .totalItems(totalHits)
                    .totalPages(totalPages)
                    .hasNext(validPageIndex + 1 < totalPages)
                    .hasPrevious(validPageIndex > 0)
                    .build();

        } catch (Exception e) {
            log.warn("Không thể tìm kiếm từ Elasticsearch ({}). Tự động fallback về cơ sở dữ liệu MySQL.", e.getMessage());
            Page<Product> fallbackPage = productRepository.findByFilters(keyword, categoryId, null, true, dbPageable);
            return PageResponse.<ProductResponse>builder()
                    .items(productMapper.toListDto(fallbackPage.getContent()))
                    .currentPage(fallbackPage.getNumber() + 1)
                    .pageSize(fallbackPage.getSize())
                    .totalItems(fallbackPage.getTotalElements())
                    .totalPages(fallbackPage.getTotalPages())
                    .hasNext(fallbackPage.hasNext())
                    .hasPrevious(fallbackPage.hasPrevious())
                    .build();
        }
    }

    private ProductResponse toProductResponse(ProductDocument doc) {
        if (doc == null) return null;
        return ProductResponse.builder()
                .id(doc.getId())
                .code(doc.getCode())
                .name(doc.getName())
                .season(doc.getSeason())
                .isActive(doc.getIsActive())
                .description(doc.getDescription())
                .categoryId(doc.getCategoryId())
                .categoryName(doc.getCategoryName())
                .brandId(doc.getBrandId())
                .brandName(doc.getBrandName())
                .variants(doc.getVariants() != null ? doc.getVariants().stream()
                        .map(v -> ProductVariantResponse.builder()
                                .id(v.getId())
                                .productId(doc.getId())
                                .sku(v.getSku())
                                .barcode(v.getBarcode())
                                .size(v.getSize())
                                .color(v.getColor())
                                .costPrice(v.getCostPrice())
                                .retailPrice(v.getRetailPrice())
                                .imageUrl(v.getImageUrl())
                                .build())
                        .toList() : Collections.emptyList())
                .build();
    }
}
