package com.spring.demo_tx;

import com.spring.demo_tx.entity.Product;
import com.spring.demo_tx.repository.OrderRepository;
import com.spring.demo_tx.repository.ProductRepository;
import com.spring.demo_tx.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Ý tưởng ngược vơi pessimistic lock: KHÔNG KHOÁ GÌ CẢ, ai cũng đọc và xử lý thoari mái. Chỉ đến lúc ghi, DB mới kiếm tra xem dữ liệu có bị người khác sửa trong lúc mình đang xử lý không
 * Nếu có thì transaction của mình thất bại
 * cơ chế dựa vào cột version
 * UPDATE product SET stock = ?, version = version + 1
 * WHERE id = ? AND version = ? -- version lúc mình đọc
 * Nếu người khác đã cập nhật trước thì version sẽ tăng lên => câu UPDATE của mình khớp 0 dòng và Hibernate ném exception
 */
@SpringBootTest
public class OptimisticTest {
    @Autowired OrderService orderService;
    @Autowired ProductRepository productRepo;
    @Autowired OrderRepository orderRepo;

    @Test
    void fiftyPeopleBuyAtOnce() throws Exception {
        orderRepo.deleteAll();
        Product p = productRepo.findById(1L).orElseThrow();
        p.setStock(10);
        productRepo.save(p);

        int threads = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger conflict = new AtomicInteger();   // thua vì xung đột version
        AtomicInteger outOfStock = new AtomicInteger(); // hết hàng thật
        AtomicInteger other = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    orderService.buyOptimistic(1L, 1);
                    success.incrementAndGet();
                } catch (ObjectOptimisticLockingFailureException e) {
                    conflict.incrementAndGet();
                } catch (Exception e) {
                    if ("Hết hàng".equals(e.getMessage())) outOfStock.incrementAndGet();
                    else { other.incrementAndGet(); e.printStackTrace(); }
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();
        done.await();
        pool.shutdown();

        System.out.println("Thành công:        " + success.get());
        System.out.println("Thua do xung đột:  " + conflict.get());
        System.out.println("Hết hàng thật:     " + outOfStock.get());
        System.out.println("Lỗi khác:          " + other.get());
        System.out.println("Số order:          " + orderRepo.count());
        System.out.println("Stock còn lại:     " + productRepo.findById(1L).orElseThrow().getStock());
    }
}
