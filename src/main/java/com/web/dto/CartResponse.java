package com.web.dto;

import com.web.entity.Product;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class CartResponse {

    private Product product;

    private Integer quantity;

}
