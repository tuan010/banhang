package com.spring.demo_tx.service;

import com.spring.demo_tx.entity.PurchaseOrder;

import org.springframework.stereotype.Service;

import com.spring.demo_tx.entity.Product;
import com.spring.demo_tx.repository.OrderRepository;
import com.spring.demo_tx.repository.ProductRepository;
import org.springframework.transaction.annotation.Transactional;

@Service
public class OrderService {
    private final ProductRepository productRepo;
    private final OrderRepository orderRepo;

    public OrderService(ProductRepository productRepo, OrderRepository orderRepo){
        this.productRepo = productRepo;
        this.orderRepo = orderRepo;
    }

    //chưua có transaction
    @Transactional
    public void buy(Long productId, int qty){
        Product p = productRepo.findByIdForUpdate(productId).orElseThrow();
        if(p.getStock() < qty){
            throw new RuntimeException("Het hang");
        }

        orderRepo.save(new PurchaseOrder(productId, qty)); // (1) tạo đơn

        if(qty > 5) throw new RuntimeException("Gia lap loi khi tru kho"); // lỗi gữa chừng

        p.setStock(p.getStock() - qty); //(2) từ kho

        productRepo.save(p);
    }

    @Transactional
    public void buyOptimistic(Long productId, int qty){
        Product p = productRepo.findById(productId).orElseThrow();
        if(p.getStock() < qty){
            throw new RuntimeException("Het hang");
        }

        orderRepo.save(new PurchaseOrder(productId, qty));
        p.setStock(p.getStock() - qty);
        productRepo.save(p);
    }
}
// Không có transaction: order được lưu nhưng kho không  bị trừ => dữ liệu lệch
// Có @Transactional: gặp lỗi thì cả 2 thao tác cùng bị rollback => dữ liệu nhất quán
// Lý do đúng để dùng pessimistic laf khi xung đột xảy ra dày đặc: nếu dùng optimistic phần lớn request sẽ thất bại và phải retry liên tục. Retry nhiều thì tạo thêm tải cho DB, có khi còn tệ hơn là xếp hàng chờ
//Một ứng dụng kinh điển của optimistic nên biết
//
//Chỉnh sửa qua form: hai admin cùng mở một bài viết, mỗi người sửa trong 5 phút rồi bấm lưu. Không thể giữ khóa DB suốt 5 phút trong lúc người dùng đang gõ. Cách làm là gửi version xuống client cùng dữ liệu. Khi lưu, nếu version đã thay đổi thì báo "Bài viết đã bị người khác sửa, vui lòng tải lại". Đây là ví dụ rất thuyết phục khi phỏng vấn.
//
//Câu trả lời mẫu: "Cả hai đều đảm bảo đúng dữ liệu. Pessimistic khóa dòng ngay khi đọc, người sau phải chờ, phù hợp khi xung đột thường xuyên và transaction ngắn, nhưng có rủi ro deadlock và cạn connection.
// Optimistic không khóa, kiểm tra version lúc ghi, ai thua thì retry. Nó phù hợp khi xung đột hiếm, hoặc khi luồng sửa kéo dài qua nhiều request như form chỉnh sửa.
// Còn với flash sale có xung đột cực cao, em sẽ dùng atomic update hoặc Redis thay vì cả hai cách này."