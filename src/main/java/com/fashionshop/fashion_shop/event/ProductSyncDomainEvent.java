package com.fashionshop.fashion_shop.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

@Getter
public class ProductSyncDomainEvent extends ApplicationEvent {
    private final Long productId;
    private final SyncAction action;
    private final Boolean isActive;

    public ProductSyncDomainEvent(Object source, Long productId, SyncAction action, Boolean isActive) {
        super(source);
        this.productId = productId;
        this.action = action;
        this.isActive = isActive;
    }

    public ProductSyncDomainEvent(Object source, Long productId, SyncAction action) {
        this(source, productId, action, null);
    }
}
