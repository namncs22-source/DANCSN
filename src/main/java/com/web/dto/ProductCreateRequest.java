package com.web.dto;
import lombok.Data;

import java.util.List;

@Data
public class ProductCreateRequest {

    private String name;
    private String code;
    private String slug;
    private String image;
    private Double price;
    private Double oldPrice;
    private Float weight;
    private String description;
    private String shortDescription;
    private String metaTitle;
    private String metaDescription;
    private List<Long> categoryIds;
    private Boolean active;
    private Long stock;

    private String author;

    private String publishHouse;

    private String size;

    private Integer publishYear;

    private Integer numPage;

    private String coverType;

    private List<String> imageLinks;

}
