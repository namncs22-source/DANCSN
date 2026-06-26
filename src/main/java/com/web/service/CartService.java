package com.web.service;

import com.web.dto.CartRequest;
import com.web.dto.CartResponse;
import com.web.dto.CartSession;
import com.web.dto.Result;
import com.web.entity.Cart;
import com.web.entity.DiscountProduct;
import com.web.entity.Product;
import com.web.entity.User;
import com.web.repository.CartRepository;
import com.web.repository.DiscountProductRepository;
import com.web.repository.ProductRepository;
import com.web.utils.TypeSystem;
import com.web.utils.UserUtils;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class CartService {

    @Autowired
    private CartRepository cartRepository;


    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private DiscountProductRepository discountProductRepository;

    @Autowired
    private DiscountProductService discountProductService;

    @Autowired
    private UserUtils userUtils;


    public Result<Integer> addCart(HttpSession session, CartRequest cartRequest){
        User user = userUtils.getUserWithAuthority();
        if(user == null){
            return addCartToSession(session, cartRequest);
        }
        else{
            return addCartToDatabase(user.getId(), cartRequest);
        }
    }

    public Result<Double> updateQuantity(HttpSession session, Integer quantity, Long productDetailId){
        User user = userUtils.getUserWithAuthority();
        if(user == null){
            return updateQuantityNotLogin(productDetailId, quantity, session);
        }
        else{
            return updateQuantityWhenLogin(productDetailId, quantity, user.getId(), session);
        }
    }

    public List<CartResponse> myCart(HttpSession session){
        User user = userUtils.getUserWithAuthority();
        if(user == null){
            return getByNotLogin(session);
        }
        else{
            return getCartUserLogged(session, user.getId());
        }
    }

    public List<CartResponse> myCartCheckout(HttpSession session, List<Long> details){
        User user = userUtils.getUserWithAuthority();
        List<CartResponse> cartResponse = new ArrayList<>();
        if(user == null){
            cartResponse = getByNotLogin(session);
        }
        else{
            cartResponse = getCartUserLogged(session, user.getId());
        }

        List<Long> availableIds = new ArrayList<>();
        for(CartResponse c : cartResponse){
            availableIds.add(c.getProduct().getId());
        }
        // Kiểm tra nếu có detailId nào không tồn tại trong cart -> throw lỗi
        for (Long d : details) {
            if (!availableIds.contains(d)) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Product not found");
            }
        }
        // Lọc danh sách cartDetails theo detailIds
        List<CartResponse> filtered = cartResponse
                .stream()
                .filter(c -> details.contains(c.getProduct().getId()))
                .toList();

        return filtered;
    }

    public Result<Map<String, Object>> deleteCart(HttpSession session, Long idProductDetail) {
        User user = userUtils.getUserWithAuthority();

        if(user == null){
            return deleteNotLogin(session, idProductDetail);
        }
        else{
            return deleteWhenLogin(idProductDetail, user.getId());
        }
    }

    public List<CartResponse> getByNotLogin(HttpSession session){
        List<CartResponse> responses = new ArrayList<>();
        if(session.getAttribute(TypeSystem.cartName) == null){
            List<CartSession> list = new ArrayList<>();
            session.setAttribute(TypeSystem.cartName, list);
        }
        List<CartSession> list = (List<CartSession>) session.getAttribute(TypeSystem.cartName);
        for(CartSession c : list){
            CartResponse cartResponse = new CartResponse();
            cartResponse.setProduct(c.getProduct());
            cartResponse.setQuantity(c.getQuantity());
            responses.add(cartResponse);
        }
        return responses;
    }

    public List<CartResponse> getCartUserLogged(HttpSession session,Long userId){
        List<CartResponse> responses = new ArrayList<>();
        List<Cart> carts = cartRepository.findByUserId(userId);
        for(Cart c : carts){
            DiscountProduct discountProduct = discountProductRepository.findActiveDiscount(c.getProduct().getId(), LocalDateTime.now());
            if(discountProduct != null){
                c.getProduct().setOlePrice(c.getProduct().getPrice());
                c.getProduct().setPrice(discountProductService.calculatePrice(c.getProduct(), discountProduct));
            }
            CartResponse cartResponse = new CartResponse();
            cartResponse.setProduct(c.getProduct());
            cartResponse.setQuantity(c.getQuantity());
            responses.add(cartResponse);
        }
        return responses;
    }



    public Integer getQuantityCart(HttpSession session){
        User user = userUtils.getUserWithAuthority();
        if(user == null){
            if(session.getAttribute(TypeSystem.cartName) == null){
                return 0;
            }
            else{
                List<CartSession> list = (List<CartSession>) session.getAttribute(TypeSystem.cartName);
                return list.size();
            }
        }
        else{
            mergeCart(session);
            return cartRepository.countByUser(user.getId()).intValue();
        }
    }

    public Result<Integer> addCartToSession(HttpSession session, CartRequest cartRequest){
        if(session.getAttribute(TypeSystem.cartName) == null){
            List<CartSession> list = new ArrayList<>();
            session.setAttribute(TypeSystem.cartName, list);
        }

        List<CartSession> list = (List<CartSession>) session.getAttribute(TypeSystem.cartName);
        if(cartRequest.getQuantity() < 1){
            return new Result<>(false, list.size(),"Số lượng phải lớn hơn 0");
        }
        for(CartSession c : list){
            if(c.getProduct().getId().equals(cartRequest.getId())){
                c.setQuantity(c.getQuantity() + cartRequest.getQuantity());
                return new Result<>(true, list.size(), "Đã cập nhật số lượng sản phẩm trong giỏ hàng");
            }
        }

        Product product = productRepository.findById(cartRequest.getId()).get();
        DiscountProduct discountProduct = discountProductRepository.findActiveDiscount(product.getId(), LocalDateTime.now());
        if(discountProduct != null){
            product.setOlePrice(product.getPrice());
            product.setPrice(discountProductService.calculatePrice(product, discountProduct));
        }
        CartSession cartSession = new CartSession(product, cartRequest.getQuantity());
        list.add(cartSession);
        session.setAttribute(TypeSystem.cartName, list);
        Result<Integer> result = new Result<>(true, list.size(),"Thêm giỏ hàng thành công");
        return result;
    }

    public Result<Integer> addCartToDatabase(Long userId, CartRequest cartRequest){
        if(cartRepository.findIdByUserAndProductDetail(userId, cartRequest.getId()) != null){
            Result<Integer> result = new Result<>(false, cartRepository.countByUser(userId).intValue(),"Sản phẩm đã có trong giỏ hàng");
            return result;
        }
        Cart cart = new Cart();
        cart.setProduct(productRepository.findById(cartRequest.getId()).get());
        cart.setQuantity(cartRequest.getQuantity());
        cart.setUserId(userId);
        cartRepository.save(cart);
        Result<Integer> result = new Result<>(true, cartRepository.countByUser(userId).intValue(),"Thêm giỏ hàng thành công");
        return result;
    }

    public Result<Map<String, Object>> deleteNotLogin(HttpSession session, Long productId){
        if(session.getAttribute(TypeSystem.cartName) == null){
            List<CartSession> list = new ArrayList<>();
            session.setAttribute(TypeSystem.cartName, list);
        }

        List<CartSession> list = (List<CartSession>) session.getAttribute(TypeSystem.cartName);
        Boolean check = false;
        for(int i=0; i< list.size(); i++){
            if(list.get(i).getProduct().getId().equals(productId)){
                check = true;
                list.remove(i);
                break;
            }
        }

        Map<String, Object> map = new HashMap<>();
        map.put("size", list.size());
        map.put("total", totalAmount(session));
        return new Result<>(check, map,check==false?"Có lỗi khi xóa":"Xóa giỏ hàng thành công");
    }

    public Result<Map<String, Object>> deleteWhenLogin(Long productDetailId, Long userId){
        int numRecordDel = cartRepository.deleteByUserAndDetailId(userId, productDetailId);

        Map<String, Object> map = new HashMap<>();
        map.put("size", cartRepository.countByUser(userId));
        map.put("total", cartRepository.totalCartByUser(userId));
        return new Result<>(numRecordDel > 0, map,numRecordDel < 1?"Có lỗi khi xóa":"Xóa giỏ hàng thành công");
    }

    public Double totalAmount(HttpSession session){
        User user = userUtils.getUserWithAuthority();
        Double amount = 0D;
        if(user == null){
            if(session.getAttribute(TypeSystem.cartName) == null){
                List<CartSession> list = new ArrayList<>();
                session.setAttribute(TypeSystem.cartName, list);
            }

            List<CartSession> list = (List<CartSession>) session.getAttribute(TypeSystem.cartName);
            for(CartSession c : list){
                if(c.getProduct().getPrice() == null){
                    amount += c.getQuantity() * c.getProduct().getPrice();
                }
                else {
                    amount += c.getQuantity() * c.getProduct().getPrice();
                }
            }
        }
        else{
            amount = cartRepository.totalCartByUser(user.getId());
        }
        return amount;
    }

    public void mergeCart(HttpSession session){
        User user = userUtils.getUserWithAuthority();
        if(user != null){
            if(session.getAttribute(TypeSystem.cartName) != null){
                List<CartSession> list = (List<CartSession>) session.getAttribute(TypeSystem.cartName);
                List<Cart> cartsMerge = new ArrayList<>();
                for(CartSession c : list){
                    Long idCart = cartRepository.findIdByUserAndProductDetail(user.getId(), c.getProduct().getId());
                    if(idCart == null){
                        Cart cart = new Cart();
                        cart.setQuantity(c.getQuantity());
                        cart.setUserId(user.getId());
                        cart.setProduct(c.getProduct());
                        cartsMerge.add(cart);
                    }
                }
                if(cartsMerge.size() > 0){
                    cartRepository.saveAll(cartsMerge);
                }
            }
        }
    }

    public Result<Double> updateQuantityNotLogin(Long productId, Integer quantity, HttpSession session){
        if(session.getAttribute(TypeSystem.cartName) == null){
            List<CartSession> list = new ArrayList<>();
            session.setAttribute(TypeSystem.cartName, list);
        }
        List<CartSession> list = (List<CartSession>) session.getAttribute(TypeSystem.cartName);
        Boolean check = false;
        Double total = totalAmount(session);
        if(!quantity.equals(1) && !quantity.equals(-1)){
            return new Result<>(check, total, "Số lượng phải là 1 hoặc -1");
        }

        for(int i=0; i< list.size(); i++){
            if(list.get(i).getProduct().getId().equals(productId)){
                Integer quan = list.get(i).getQuantity() + quantity;
                if(quan == 0){
                    return new Result<>(check, total, "Số lượng không được = 0");
                }
                else{
                    check = true;
                    list.get(i).setQuantity(quan);
                }
            }
        }
        total = totalAmount(session);
        return new Result<>(check, total,check==false?"Có lỗi khi thay đổi số lượng":"Thay đô số lượng thành công");
    }

    public Result<Double> updateQuantityWhenLogin(Long productDetailId, Integer quantity, Long userId, HttpSession session){
        Integer quantityCart = cartRepository.getQuantityByDetailAndUser(productDetailId, userId);
        if(quantityCart == null){
            return new Result<>(false, totalAmount(session), "Không tồn tại giỏ hàng");
        }
        else if(!quantity.equals(1) && !quantity.equals(-1)){
            return new Result<>(false, totalAmount(session), "Số lượng phải là 1 hoặc -1");
        }
        else{
            Integer quan = quantityCart + quantity;
            if(quan < 1){
                return new Result<>(false, totalAmount(session), "Số lượng không được < 0");
            }
            else{
                cartRepository.updateQuantity(userId,productDetailId, quan);
                return new Result<>(true, totalAmount(session), "Cập nhật số lượng thành công");
            }
        }
    }

    /**
     * Xóa các sản phẩm đã đặt hàng ra khỏi giỏ hàng sau khi checkout thành công.
     * Xử lý cả 2 trường hợp: chưa đăng nhập (session) và đã đăng nhập (database).
     */
    public void clearCartAfterCheckout(HttpSession session, List<Long> productIds) {
        User user = userUtils.getUserWithAuthority();
        if (user == null) {
            // Giỏ hàng lưu trong session
            if (session.getAttribute(TypeSystem.cartName) != null) {
                List<CartSession> list = (List<CartSession>) session.getAttribute(TypeSystem.cartName);
                list.removeIf(c -> productIds.contains(c.getProduct().getId()));
                session.setAttribute(TypeSystem.cartName, list);
            }
        } else {
            // Giỏ hàng lưu trong database
            for (Long productId : productIds) {
                cartRepository.deleteByUserAndDetailId(user.getId(), productId);
            }
        }
    }

    public Float getWeightCart(HttpSession session, CartResponse cartResponse){
        return null;
    }

    public Float getWeightCart(HttpSession session, List<CartResponse> cartResponse){
        Float total = 0F;
        for(CartResponse c : cartResponse){
            total += c.getProduct().getWeight() * c.getQuantity();
        }
        return total;
    }
}
