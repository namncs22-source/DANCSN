package com.web.api.admin;

import com.web.dto.ProductCreateRequest;
import com.web.dto.ProductDetailAdmin;
import com.web.dto.ProductSearchAdmin;
import com.web.dto.ProductView;
import com.web.entity.Product;
import com.web.entity.ProductImage;
import com.web.repository.ProductImageRepository;
import com.web.repository.ProductRepository;
import com.web.service.ProductService;
import com.web.utils.TypeSystem;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping(TypeSystem.ADMIN_URL+ "/api/product")
public class ProductAdminApi {

    @Autowired
    private ProductService productService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private ProductImageRepository productImageRepository;

    @PostMapping("/save")
    public ResponseEntity<?> save(@RequestBody ProductCreateRequest productCreateRequest){
        Product result = productService.createProduct(productCreateRequest);
        return new ResponseEntity<>(result, HttpStatus.OK);
    }


    @PostMapping("/update")
    public ResponseEntity<?> update(@RequestBody ProductCreateRequest productCreateRequest, @RequestParam Long id){
        Product result = productService.updateProduct(productCreateRequest, id);
        return new ResponseEntity<>(result, HttpStatus.CREATED);
    }

    @GetMapping("/find-by-id")
    public ResponseEntity<?> findById(@RequestParam Long id){
        Product result = productService.findById(id);
        List<ProductImage> productImages = productImageRepository.findByProduct(id);
        ProductDetailAdmin productDetailAdmin = new ProductDetailAdmin(result,productImages);
        return new ResponseEntity<>(productDetailAdmin, HttpStatus.CREATED);
    }


    @PostMapping("/filter")
    public ResponseEntity<?> filter(@RequestBody ProductSearchAdmin productSearchAdmin, Pageable pageable){
        Page<Product> result = productService.allProductByAdmin(productSearchAdmin, pageable);
        return new ResponseEntity<>(result, HttpStatus.OK);
    }

    @GetMapping("/filter-get")
    public ResponseEntity<?> filter( Pageable pageable){
        Page<Product> result = productRepository.findAll(pageable);
        return new ResponseEntity<>(result, HttpStatus.OK);
    }

    @DeleteMapping("/delete-image")
    public ResponseEntity<?> deleteImage(@RequestParam Long id){
        productImageRepository.deleteById(id);
        return new ResponseEntity<>(HttpStatus.OK);
    }


    @DeleteMapping("/delete-product")
    public ResponseEntity<?> deleteProduct(@RequestParam Long id){
        productService.deleteProduct(id);
        return new ResponseEntity<>(HttpStatus.OK);
    }

    @GetMapping("/product-admin")
    public ResponseEntity<?> productAdmin(@RequestParam(defaultValue = "") String search, Pageable pageable){
        Page<Product> result = productService.getProductAdmin(pageable, search);
        return new ResponseEntity<>(result, HttpStatus.OK);
    }

    @PostMapping("/all-product-admin")
    public ResponseEntity<?> productAdminByCategory(@RequestBody List<Long> categories){
        List<ProductView> result = productRepository.findByCategoryIds(categories);
        return new ResponseEntity<>(result, HttpStatus.OK);
    }


}
