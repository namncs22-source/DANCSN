package com.web.dto;

import com.web.entity.Product;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@AllArgsConstructor
public class CartSession {

    private Product product;

    private Integer quantity;

}
