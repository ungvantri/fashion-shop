package com.fashionshop.fashion_shop.document;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(indexName = "customers")
@Setting(settingPath = "elasticsearch/customer-settings.json")
public class CustomerDocument {

    @Id
    private Long id;

    @MultiField(
            mainField = @Field(type = FieldType.Text, analyzer = "vietnamese_analyzer"),
            otherFields = {
                    @InnerField(suffix = "keyword", type = FieldType.Keyword)
            }
    )
    private String fullName;

    @Field(type = FieldType.Keyword)
    private String phone;

    @Field(type = FieldType.Long)
    private Long tierId;

    @Field(type = FieldType.Keyword)
    private String tierName;

    @Field(type = FieldType.Double)
    private Double totalSpent;

    @Field(type = FieldType.Integer)
    private Integer currentPoints;

    @Field(type = FieldType.Boolean)
    private Boolean isActive;
}
