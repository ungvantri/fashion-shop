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
public class CustomerSyncMessage implements Serializable {
    private Long customerId;
    private SyncAction action;
    private Long timestamp;
}
