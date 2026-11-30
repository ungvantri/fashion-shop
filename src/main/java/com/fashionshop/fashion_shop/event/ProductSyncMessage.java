package com.fashionshop.fashion_shop.event;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductSyncMessage implements Serializable {
    private Long productId;
    private SyncAction action;
    private Boolean isActive;
    private Long timestamp;
}
