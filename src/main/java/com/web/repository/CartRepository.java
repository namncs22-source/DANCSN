package com.web.repository;

import com.web.entity.Cart;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Repository
public interface CartRepository extends JpaRepository<Cart, Long> {

    List<Cart> findByUserId(Long userId);

    @Query("select count(c.id) from Cart c where c.userId = ?1")
    Long countByUser(Long userId);

//    @Query(value = "SELECT COALESCE(\n" +
//            "    CAST(SUM(\n" +
//            "        c.quantity * \n" +
//            "        CASE \n" +
//            "            WHEN pd.price IS NULL THEN p.price \n" +
//            "            ELSE pd.price \n" +
//            "        END\n" +
//            "    ) AS DOUBLE),\n" +
//            "    0\n" +
//            ") AS total_cart\n" +
//            "FROM carts c\n" +
//            "INNER JOIN product_detail pd ON pd.id = c.product_detail_id\n" +
//            "INNER JOIN product p ON p.id = pd.product_id\n" +
//            "WHERE c.user_id = ?1;\n", nativeQuery = true)
//    Double totalCartByUser(Long userId);

    @Query(value = "select coalesce(cast(sum(c.quantity * c.product.price) as double ), 0) from Cart c where c.userId = ?1")
    Double totalCartByUser(Long userId);

    @Query("select c.id from Cart c where c.userId = ?1 and c.product.id = ?2")
    Long findIdByUserAndProductDetail(Long userId, Long id);

    @Modifying
    @Transactional
    @Query("delete from Cart c where c.userId = ?1 and c.product.id = ?2")
    int deleteByUserAndDetailId(Long userId, Long detailId);

    @Query("select c.quantity from Cart c where c.product.id = ?1 and c.userId = ?2")
    Integer getQuantityByDetailAndUser(Long productDetailId, Long userId);

    @Modifying
    @Transactional
    @Query("update Cart c set c.quantity = ?3 where c.userId = ?1 and c.product.id = ?2")
    int updateQuantity(Long userId, Long detailId, Integer quantity);

    @Modifying
    @Transactional
    @Query("delete from Cart c where c.product.id = ?1")
    int deleteByProduct(Long productId);
}