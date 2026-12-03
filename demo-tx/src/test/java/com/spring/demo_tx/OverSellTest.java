package com.spring.demo_tx;

import com.spring.demo_tx.entity.Product;
import com.spring.demo_tx.repository.OrderRepository;
import com.spring.demo_tx.repository.ProductRepository;
import com.spring.demo_tx.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Kịch bản: tồn kho chỉ còn 10 chiếc, 50 người bấm mua hàng cùng lúc, mỗi người mua 1. Kết quả đúng phải là 10 nguời mua được, 40 người nhận lỗi "HÊT HÀNG"
 * Kết quả 3 lần chạy test khi CHƯA CÓ PESSIMISTIC LOCK
 * LẦN 1:
 * Mua thành công: 50
 * Bị từ chối:     0
 * Hibernate: select count(*) from orders po1_0
 * Số order:       50
 * Hibernate: select p1_0.id,p1_0.name,p1_0.stock from product p1_0 where p1_0.id=?
 * Stock còn lại:  4
 * LẦN 2:
 * Mua thành công: 50
 * Bị từ chối:     0
 * Hibernate: select count(*) from orders po1_0
 * Số order:       50
 * Hibernate: select p1_0.id,p1_0.name,p1_0.stock from product p1_0 where p1_0.id=?
 * Stock còn lại:  5
 * LẦN 3
 * Mua thành công: 50
 * Bị từ chối:     0
 * Hibernate: select count(*) from orders po1_0
 * Số order:       50
 * Hibernate: select p1_0.id,p1_0.name,p1_0.stock from product p1_0 where p1_0.id=?
 * Stock còn lại:  4
 *
 * Câu hỏi 1: Tại sao đã có @Transactional rồi mà vẫn bán được hơn 10 chiếc điện thoại?
 * Câu hỏi 2: Nhìn vào số order và stock còn lại: cộng lại có khớp với 10 không? Nếu không khớp thì phần chênh leejch đi đâu?
 *
 * TRẢ LỜI
 * Câu 1: Ở đay xảy ra hiện tượng race condition, nhưng không phải "biến dùng chung trong bộ nhớ". Mình tạo ra 50 thread và mỗi thread chạy trong một transaction riêng, và thứ bị tranh chấp là "MỘT DÒNG DỮ LIỆU TRONG DB
 * @Transactional đảm bảo atomicity (tất cả hoặc k gì cả), nhưng không tự chống được race condition. Ở mức isolation mặc định của MySQL(REAPEATABLEREAD), câu SELECT thường KHÔNG KHOÁ DÒNG, nên nhiều transaction cùng đọc được
 * stock = 10, cùng thấy "còn hàng", và cùng đi tạo order
 *
 * Câu 2: Phần lệch đó gọi là ghost update (caajp nhật bị mất)
 * Thời điểm	Transaction A	            Transaction B
 * 1	        Đọc stock = 10
 * 2		                                Đọc stock = 10
 * 3	        10 ≥ 1, tạo order	        10 ≥ 1, tạo order
 * 4	        Ghi stock = 10 − 1 = 9, commit
 * 5		                                Ghi stock = 10 − 1 = 9, commit (đè lên A)
 * Bán được 2 chiếc nhưng chỉ giảm 1 lần, Lần trừ của A bị B ghi đè. Trong thí nghiệm này thì 50 order nhưng kho chỉ giảm 6 (lần chạy cuối), tức là 44 lần trừ kho đã bị ghi đè mất
 * Vì sao stock còn 4 hoặc 5, không phải 9? Vì SpringBoot dùng HikariCP mặc định 10 connection. 50 thread không chạy cùng lúc hết, mà đi thành từng đợt khoảng 10 transaction. Đợt sau đọc được giá trị đợt trước đã ghi, nên stock giảm ần một chú qua mỗi đợt
 * , nhung không bao giờ về 0. Vì thế cả 50 người đều qua được bước kiểm tra
 * Câu trả lời mẫu: "@Transactional chỉ đảm bảo atomicity. Với luồng độc, kiểm tra rồi ghi (check-then-act), các transaction song song cùng đọc 1 giá trị cũ, nên vừa bị bán vượt tồn kho, vừa bị lost update. Muốn chặn thì phải dùng lock: pessimistic lock bằng
 * SELECT ... FOR UPDATE, hoặc optimistic lock bằng cột version
 * =============================================================
 * SAU KHI THÊM PESSIMISTIC LOCK: Ý tưởng, khi đọc sản phẩm thì khoá luôn dòng đó. Transaction khác muốn đọc để mua thì phải XẾP HÀNG CHỜ cho tới khi transaction trước commit
 * LẦN 1
 * Câu lệnh select trong bảng product đã có phần update ở cuối
 * Mua thành công: 10
 * Bị từ chối:     40
 * Hibernate: select count(*) from orders po1_0
 * Số order:       10
 * Hibernate: select p1_0.id,p1_0.name,p1_0.stock from product p1_0 where p1_0.id=?
 * Stock còn lại:  0
 * LẦN 2
 * Mua thành công: 10
 * Bị từ chối:     40
 * Hibernate: select count(*) from orders po1_0
 * Số order:       10
 * Hibernate: select p1_0.id,p1_0.name,p1_0.stock from product p1_0 where p1_0.id=?
 * Stock còn lại:  0
 * LẦN 3
 * Mua thành công: 10
 * Bị từ chối:     40
 * Hibernate: select count(*) from orders po1_0
 * Số order:       10
 * Hibernate: select p1_0.id,p1_0.name,p1_0.stock from product p1_0 where p1_0.id=?
 * Stock còn lại:  0
 * Câu hỏi: Pessimistic lock chạy đúng, nhưng nó phải đánh đổi điều gì?
 * Câu trả lời
 * 1. Cạn connection pool: mõi request đang chờ khoá vẫn giữ 1 connection DB. Pool mặc định chỉ có 10, nên 10 request chờ là đủ chiếm hết pool. Khi đó cả những API k liên quan (xem danh sách, đăng nhập,...) cung bị
 * treo. Đây là hệ quả nguy hiểm nhất, nguy hiểm hơn cả chờ lâu
 * 2. Lock timeout: MySQL chỉ mặc định cho chờ khoá 50 giây (innodb_lock_wait_timeout). Quá thời gian đó request lỗi
 * 3. Deadlock: Nếu 1 transaction khoá nhiều dòng (ví dụ giỏ hàng có 2 sản phẩm) transaction A khoá SP1 rôi chờ SP2, transaction B khoá SP2 rồi chờ SP1, thì kẹt nhau.Cách tránh là luôn khoá theo cùng 1 thứ tự, ví dụ sắp xếp tăng dần theo id
 * khoá này nằm ở DB, nên vẫn đúng khi app chạy 2 pod. Còn nếu dùng synchronized trong JAva thì chỉ khoá được trong 1 pod
 * Câu trả lời mẫu:
 * Pessimistic lock đảm bảo đúng dữ liệu nhưng các request phari xếp hàng, nên thông lượng giảm. Request chờ khoá vẫn giữ connection, có thể làm cạn pool và kéo theo các api khác. Ngoaif ra con rủi ro locktimeout và deadlock khi khoá nhiều dòng
 * Vì vajay nó phù hợp khi xung dđột thường xueeen và cần đúng tuyệt đối, như trừ tiền hay truwf kho, và transaction phải thật ngắn
 */
@SpringBootTest
public class OverSellTest {
    @Autowired OrderService orderService;
    @Autowired ProductRepository productRepo;
    @Autowired OrderRepository orderRepo;

    @Test
    void fiftyPeopleBuyAtOnce() throws Exception {
        // Chuẩn bị: xóa order cũ, đặt tồn kho = 10
        orderRepo.deleteAll();
        Product p = productRepo.findById(1L).orElseThrow();
        p.setStock(10);
        productRepo.save(p);

        int threads = 50;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);       // "tiếng súng" xuất phát
        CountDownLatch done = new CountDownLatch(threads);  // đợi tất cả chạy xong
        AtomicInteger success = new AtomicInteger();
        AtomicInteger fail = new AtomicInteger();

        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();              // mọi thread đứng chờ ở đây
                    orderService.buy(1L, 1);
                    success.incrementAndGet();
                } catch (Exception e) {
                    fail.incrementAndGet();
                } finally {
                    done.countDown();
                }
            });
        }

        start.countDown();   // cho 50 thread chạy cùng lúc
        done.await();
        pool.shutdown();

        System.out.println("Mua thành công: " + success.get());
        System.out.println("Bị từ chối:     " + fail.get());
        System.out.println("Số order:       " + orderRepo.count());
        System.out.println("Stock còn lại:  " + productRepo.findById(1L).orElseThrow().getStock());
    }

}
