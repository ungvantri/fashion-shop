package com.fashionshop.fashion_shop.service.impl;

import com.fashionshop.fashion_shop.dto.excel.ProductExcelRowDto;
import com.fashionshop.fashion_shop.dto.request.ProductRequest;
import com.fashionshop.fashion_shop.dto.request.ProductVariantRequest;
import com.fashionshop.fashion_shop.dto.response.PageResponse;
import com.fashionshop.fashion_shop.dto.response.ProductImportResponse;
import com.fashionshop.fashion_shop.dto.response.ProductResponse;
import com.fashionshop.fashion_shop.document.ProductDocument;
import com.fashionshop.fashion_shop.entity.Brand;
import com.fashionshop.fashion_shop.entity.Category;
import com.fashionshop.fashion_shop.entity.Product;
import com.fashionshop.fashion_shop.entity.ProductVariant;
import com.fashionshop.fashion_shop.exception.ResourceNotFoundException;
import com.fashionshop.fashion_shop.mapper.ProductMapper;
import com.fashionshop.fashion_shop.mapper.ProductVariantMapper;
import com.fashionshop.fashion_shop.repository.BrandRepository;
import com.fashionshop.fashion_shop.repository.CategoryRepository;
import com.fashionshop.fashion_shop.repository.ProductElasticsearchRepository;
import com.fashionshop.fashion_shop.repository.ProductRepository;
import com.fashionshop.fashion_shop.repository.ProductVariantRepository;
import com.fashionshop.fashion_shop.service.FileStorageService;
import com.fashionshop.fashion_shop.service.ProductService;
import com.fashionshop.fashion_shop.util.ExcelHelper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
public class ProductServiceImpl implements ProductService {
    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ProductVariantRepository productVariantRepository;

    @Autowired
    private ProductMapper productMapper;

    @Autowired
    private ProductVariantMapper productVariantMapper;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private BrandRepository brandRepository;

    @Autowired
    private FileStorageService fileStorageService;

    @Autowired
    private ProductElasticsearchRepository productElasticsearchRepository;

    @Override
    public PageResponse<ProductResponse> getProducts(String search, Long categoryId, String season, Boolean isActive, Integer page, Integer size) {
        int pageIndex = (page != null && page > 0) ? page - 1 : 0;
        Pageable pageable = PageRequest.of(pageIndex, size);
        Page<Product> pageProduct = productRepository.findByFilters(search, categoryId, season, isActive, pageable);
        List<Product> products = pageProduct.getContent();
        List<ProductResponse> result = productMapper.toListDto(products);
        return PageResponse.<ProductResponse>builder()
                .items(result)
                .currentPage(pageProduct.getNumber() + 1)
                .pageSize(pageProduct.getSize())
                .totalItems(pageProduct.getTotalElements())
                .totalPages(pageProduct.getTotalPages())
                .hasNext(pageProduct.hasNext())
                .hasPrevious(pageProduct.hasPrevious())
                .build();
    }

    @Override
    @Transactional
    @CacheEvict(value = "variants", allEntries = true)
    public ProductResponse createProduct(ProductRequest productRequest) {
        Product product = productMapper.toEntity(productRequest);
        Category category = categoryRepository.findById(productRequest.getCategoryId()).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy danh mục có id: " + productRequest.getCategoryId()));
        Brand brand = null;
        if (productRequest.getBrandId() != null) {
            brand = brandRepository.findById(productRequest.getBrandId()).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhãn hiệu có id: " + productRequest.getBrandId()));
        }
        List<ProductVariant> productVariants = productVariantMapper.toListEntity(productRequest.getVariants());
        product.setCategory(category);
        product.setBrand(brand);
        product.setVariants(productVariants);
        if (productVariants != null) {
            for (ProductVariant variant : productVariants) {
                variant.setProduct(product);
            }
        }
        Product saved = productRepository.save(product);

        // Đồng bộ sang Elasticsearch
        try {
            productElasticsearchRepository.save(buildProductDocument(saved));
        } catch (Exception e) {
            log.warn("Không thể index Product ID={} vào Elasticsearch: {}", saved.getId(), e.getMessage());
        }

        return productMapper.toDto(saved);
    }

    @Override
    @Cacheable(value = "products", key = "'id:' + #id")
    public ProductResponse getProductById(Long id) {
        Product product = productRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm có id: " + id));
        return productMapper.toDto(product);
    }

    @Override
    @Transactional
    @Caching(
            put = { @CachePut(value = "products", key = "'id:' + #id") },
            evict = { @CacheEvict(value = "variants", allEntries = true) }
    )
    public ProductResponse updateProduct(Long id, ProductRequest productRequest) {
        Product product = productRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm có id: " + id));
        Category category = categoryRepository.findById(productRequest.getCategoryId()).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy danh mục có id: " + productRequest.getCategoryId()));
        Brand brand = null;
        if (productRequest.getBrandId() != null) {
            brand = brandRepository.findById(productRequest.getBrandId())
                    .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy nhãn hiệu có id: " + productRequest.getBrandId()));
        }
        product.setCode(productRequest.getCode());
        product.setName(productRequest.getName());
        product.setSeason(productRequest.getSeason());
        product.setIsActive(productRequest.getIsActive());
        product.setDescription(productRequest.getDescription());
        if (product.getVariants() == null) {
            product.setVariants(new ArrayList<>());
        }
        Set<Long> requestVariantIds = productRequest.getVariants().stream()
                .map(ProductVariantRequest::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        product.getVariants().removeIf(v -> v.getId() != null && !requestVariantIds.contains(v.getId()));

        for (ProductVariantRequest vReq : productRequest.getVariants()) {
            if (vReq.getId() != null) {
                product.getVariants().stream()
                        .filter(v -> v.getId().equals(vReq.getId()))
                        .findFirst()
                        .ifPresent(existingVariant -> {
                            existingVariant.setSku(vReq.getSku());
                            existingVariant.setBarcode(vReq.getBarcode());
                            existingVariant.setSize(vReq.getSize());
                            existingVariant.setColor(vReq.getColor());
                            existingVariant.setCostPrice(vReq.getCostPrice());
                            existingVariant.setRetailPrice(vReq.getRetailPrice());
                            existingVariant.setImageUrl(vReq.getImageUrl());
                        });
            } else {
                ProductVariant newVariant = productVariantMapper.toEntity(vReq);
                newVariant.setProduct(product);
                product.getVariants().add(newVariant);
            }
        }
        product.setCategory(category);
        product.setBrand(brand);
        productRepository.save(product);

        // Đồng bộ sang Elasticsearch
        try {
            productElasticsearchRepository.save(buildProductDocument(product));
        } catch (Exception e) {
            log.warn("Không thể cập nhật Product ID={} trong Elasticsearch: {}", product.getId(), e.getMessage());
        }

        return productMapper.toDto(product);
    }

    @Override
    @Transactional
    @CacheEvict(value = "products", key = "'id:' + #id")
    public ProductResponse updateStatusProduct(Long id, Boolean isActive) {
        Product product = productRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy sản phẩm có id: " + id));
        product.setIsActive(isActive);
        productRepository.save(product);

        // Đồng bộ trạng thái sang Elasticsearch
        try {
            productElasticsearchRepository.findById(product.getId()).ifPresent(doc -> {
                doc.setIsActive(isActive);
                productElasticsearchRepository.save(doc);
            });
        } catch (Exception e) {
            log.warn("Không thể cập nhật trạng thái Product ID={} trong Elasticsearch: {}", product.getId(), e.getMessage());
        }

        return productMapper.toDto(product);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ProductImportResponse importProductsFromS3(String fileKey) {
        List<ProductExcelRowDto> rawRows;
        try (InputStream s3InputStream = fileStorageService.getFileInputStream(fileKey)) {
            rawRows = ExcelHelper.readProductExcel(s3InputStream);
        } catch (Exception e) {
            throw new RuntimeException("Không thể đọc file từ AWS S3: " + e.getMessage(), e);
        }

        if (rawRows == null || rawRows.isEmpty()) {
            throw new IllegalArgumentException("File Excel không có dữ liệu!");
        }

        List<String> allBarcodes = rawRows.stream()
                .map(ProductExcelRowDto::getBarcode)
                .filter(b -> b != null && !b.isBlank())
                .toList();

        List<String> allSkus = rawRows.stream()
                .map(ProductExcelRowDto::getSku)
                .filter(s -> s != null && !s.isBlank())
                .toList();

        final int CHECK_BATCH_SIZE = 1000;
        Set<String> existingDbBarcodes = new HashSet<>();
        for (int i = 0; i < allBarcodes.size(); i += CHECK_BATCH_SIZE) {
            List<String> batch = allBarcodes.subList(i, Math.min(i + CHECK_BATCH_SIZE, allBarcodes.size()));
            existingDbBarcodes.addAll(productVariantRepository.findExistingBarcodes(batch));
        }

        Set<String> existingDbSkus = new HashSet<>();
        for (int i = 0; i < allSkus.size(); i += CHECK_BATCH_SIZE) {
            List<String> batch = allSkus.subList(i, Math.min(i + CHECK_BATCH_SIZE, allSkus.size()));
            existingDbSkus.addAll(productVariantRepository.findExistingSkus(batch));
        }

        Map<Long, Category> categoryMap = categoryRepository.findAll().stream()
                .collect(Collectors.toMap(Category::getId, c -> c));
        Map<Long, Brand> brandMap = brandRepository.findAll().stream()
                .collect(Collectors.toMap(Brand::getId, b -> b));

        List<String> errors = new ArrayList<>();
        Set<String> scannedBarcodesInFile = new HashSet<>();
        Set<String> scannedSkusInFile = new HashSet<>();
        List<ProductExcelRowDto> validRows = new ArrayList<>();

        for (ProductExcelRowDto row : rawRows) {
            int line = row.getRowIndex();
            if (row.getProductCode() == null || row.getProductCode().isBlank()) {
                errors.add("Dòng " + line + ": Mã sản phẩm không được để trống.");
                continue;
            }
            if (row.getBarcode() == null || row.getBarcode().isBlank()) {
                errors.add("Dòng " + line + ": Mã barcode không được để trống.");
                continue;
            }
            if (row.getSku() == null || row.getSku().isBlank()) {
                errors.add("Dòng " + line + ": Mã SKU không được để trống.");
                continue;
            }

            if (!scannedBarcodesInFile.add(row.getBarcode())) {
                errors.add("Dòng " + line + ": Trùng mã Barcode [" + row.getBarcode() + "] trong file Excel.");
                continue;
            }

            if (existingDbBarcodes.contains(row.getBarcode())) {
                errors.add("Dòng " + line + ": Mã Barcode [" + row.getBarcode() + "] đã tồn tại trên hệ thống.");
                continue;
            }

            if (!scannedSkusInFile.add(row.getSku())) {
                errors.add("Dòng " + line + ": Trùng mã SKU [" + row.getSku() + "] trong file Excel.");
                continue;
            }

            if (existingDbSkus.contains(row.getSku())) {
                errors.add("Dòng " + line + ": Mã SKU [" + row.getSku() + "] đã tồn tại trên hệ thống.");
                continue;
            }

            validRows.add(row);
        }

        Map<String, List<ProductExcelRowDto>> grouped = validRows.stream()
                .collect(Collectors.groupingBy(ProductExcelRowDto::getProductCode));

        List<Product> productsToSave = new ArrayList<>();
        int totalVariants = 0;

        for (Map.Entry<String, List<ProductExcelRowDto>> entry : grouped.entrySet()) {
            String code = entry.getKey();
            List<ProductExcelRowDto> variantRows = entry.getValue();
            ProductExcelRowDto first = variantRows.get(0);

            Category category = first.getCategoryId() != null ? categoryMap.get(first.getCategoryId()) : null;
            if (category == null) {
                errors.add("Sản phẩm [" + code + "]: Không tìm thấy Category ID " + first.getCategoryId());
                continue;
            }

            Brand brand = first.getBrandId() != null ? brandMap.get(first.getBrandId()) : null;

            Product product = Product.builder()
                    .code(code)
                    .name(first.getProductName() != null ? first.getProductName() : code)
                    .season(first.getSeason())
                    .description(first.getDescription())
                    .isActive(true)
                    .category(category)
                    .brand(brand)
                    .variants(new ArrayList<>())
                    .build();

            for (ProductExcelRowDto vRow : variantRows) {
                ProductVariant variant = ProductVariant.builder()
                        .product(product)
                        .sku(vRow.getSku())
                        .barcode(vRow.getBarcode())
                        .size(vRow.getSize() != null ? vRow.getSize() : "Freesize")
                        .color(vRow.getColor() != null ? vRow.getColor() : "Mặc định")
                        .costPrice(vRow.getCostPrice())
                        .retailPrice(vRow.getRetailPrice())
                        .imageUrl(vRow.getImageUrl())
                        .build();

                product.getVariants().add(variant);
                totalVariants++;
            }

            productsToSave.add(product);
        }

        final int SAVE_BATCH_SIZE = 50;
        int totalProductsSaved = 0;

        for (int i = 0; i < productsToSave.size(); i += SAVE_BATCH_SIZE) {
            List<Product> batchChunk = productsToSave.subList(i, Math.min(i + SAVE_BATCH_SIZE, productsToSave.size()));
            productRepository.saveAll(batchChunk);
            productRepository.flush();
            totalProductsSaved += batchChunk.size();
        }

        return ProductImportResponse.builder()
                .totalRows(rawRows.size())
                .totalProducts(totalProductsSaved)
                .totalVariants(totalVariants)
                .errors(errors)
                .build();
    }

    // ─── Helper Methods ────────────────────────────────────────────────────────

    private ProductDocument buildProductDocument(Product product) {
        List<ProductVariant> variants = product.getVariants() != null ? product.getVariants() : List.of();

        java.util.Set<String> colors = variants.stream()
                .map(ProductVariant::getColor)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());

        java.util.Set<String> sizes = variants.stream()
                .map(ProductVariant::getSize)
                .filter(java.util.Objects::nonNull)
                .collect(java.util.stream.Collectors.toSet());

        java.math.BigDecimal minPrice = variants.stream()
                .map(ProductVariant::getRetailPrice)
                .filter(java.util.Objects::nonNull)
                .min(java.util.Comparator.naturalOrder())
                .orElse(java.math.BigDecimal.ZERO);

        java.math.BigDecimal maxPrice = variants.stream()
                .map(ProductVariant::getRetailPrice)
                .filter(java.util.Objects::nonNull)
                .max(java.util.Comparator.naturalOrder())
                .orElse(java.math.BigDecimal.ZERO);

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
