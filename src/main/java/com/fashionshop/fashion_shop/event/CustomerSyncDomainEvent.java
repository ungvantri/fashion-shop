package com.fashionshop.fashion_shop.event;

import lombok.Getter;
import org.springframework.context.ApplicationEvent;

@Getter
public class CustomerSyncDomainEvent extends ApplicationEvent {
    private final Long customerId;
    private final SyncAction action;

    public CustomerSyncDomainEvent(Object source, Long customerId, SyncAction action) {
        super(source);
        this.customerId = customerId;
        this.action = action;
    }
}
