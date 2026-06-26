package com.web.controller.user;

import com.web.dto.CartResponse;
import com.web.dto.ProductView;
import com.web.service.CartService;
import com.web.service.ProductService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.List;

@Controller
public class CartController {

    @Autowired
    private CartService cartService;

    @Autowired
    private ProductService productService;

    @GetMapping({"/cart"})
    public String cartView(Model model, HttpServletRequest request, HttpSession session){
        List<CartResponse> cartResponse = cartService.myCart(session);
        Page<ProductView> productViewPage = productService.getSanPhamBanChay();
        Double totalAmount = 0D;
        for(CartResponse c : cartResponse){
            totalAmount += c.getProduct().getPrice() * c.getQuantity();
        }
        model.addAttribute("cartResponse",cartResponse);
        model.addAttribute("totalAmount",totalAmount);
        model.addAttribute("sanPhamBanChay", productViewPage.getContent());
        return "user/cart";
    }
}
