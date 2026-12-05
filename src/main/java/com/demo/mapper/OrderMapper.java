 package com.demo.mapper;

    import com.demo.model.Order;
    import java.util.List;
    import org.apache.ibatis.annotations.Mapper;
    import org.apache.ibatis.annotations.Param;

    @Mapper
    public interface OrderMapper {

        int deductStock(@Param("productId") Long productId,
        @Param("quantity") Integer quantity);

        int insertOrder(@Param("productId") Long productId,
                        @Param("quantity") Integer quantity,
                        @Param("idempotency_key") String idempotencyKey);

        Order findById(Long id);

        int cancelOrder(Long id);

        int restoreStock(@Param("productId") Long productId,
        @Param("quantity") Integer quantity);

        int payOrder(Long id);

        List<Long> findExpiredOrderIds();
    }