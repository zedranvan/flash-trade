  package com.demo;
    
    import com.demo.common.BizException;
    import com.demo.mapper.ProductMapper;
    import com.demo.service.OrderService;
    import java.util.UUID;
    import org.junit.jupiter.api.Test;
    import org.springframework.beans.factory.annotation.Autowired;
    import org.springframework.boot.test.context.SpringBootTest;
    import org.springframework.dao.DuplicateKeyException;
    
    import static org.junit.jupiter.api.Assertions.assertEquals;
    import static org.junit.jupiter.api.Assertions.assertThrows;
    
    @SpringBootTest
    class OrderServiceTest {
    
        @Autowired
        private OrderService orderService;
    
        @Autowired
        private ProductMapper productMapper;
    
        @Test
        void shouldDeductStockWhenPlaceOrder() {
            productMapper.updateStock(1L, 10);
            String key = "test-" + UUID.randomUUID();
    
            orderService.placeOrder(1L, 2, key);
    
            assertEquals(8, productMapper.findById(1L).stock());
        }
    
        @Test
        void shouldRejectDuplicateOrderAndRollbackStock() {
            productMapper.updateStock(1L, 10);
            String sameKey = "dup-" + UUID.randomUUID();
    
            orderService.placeOrder(1L, 2, sameKey);
    
            // 第二次用相同 key 下单，必须抛DuplicateKeyException，且库存保持 8 不被多扣
            assertThrows(DuplicateKeyException.class,
                    () -> orderService.placeOrder(1L, 2, sameKey));
            assertEquals(8, productMapper.findById(1L).stock());
        }
    
        @Test
        void shouldRejectNegativeQuantity() {
            BizException ex = assertThrows(BizException.class,
                    () -> orderService.placeOrder(1L, -5, "neg-1"));
            assertEquals(400, ex.getCode());
        }
    }