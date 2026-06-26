package com.web.service;

import com.web.dto.*;
import com.web.entity.*;
import com.web.enums.InvoiceStatus;
import com.web.enums.InvoiceType;
import com.web.enums.PayType;
import com.web.repository.*;
import com.web.specification.InvoiceSpecification;
import com.web.utils.EmailInvoice;
import com.web.utils.TypeSystem;
import com.web.utils.UserUtils;
import com.web.vnpay.VNPayService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.transaction.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class InvoiceService {


    @Autowired
    private CartService cartService;

    @Autowired
    private WardRepository wardRepository;

    @Autowired
    private VoucherRepository voucherRepository;

    @Autowired
    private InvoiceRepository invoiceRepository;

    @Autowired
    private InvoiceDetailRepository invoiceDetailRepository;

    @Autowired
    private UserUtils userUtils;

    @Autowired
    private EmailInvoice emailInvoice;

    @Autowired
    private HistoryInvoiceStatusRepository historyInvoiceStatusRepository;

    @Autowired
    private DiscountProductService discountProductService;

    @Autowired
    private HistoryPayRepository historyPayRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private DiscountProductRepository discountProductRepository;

    @Autowired
    private VNPayService vnPayService;

    @Value("${shipping.cost}")
    Double shipCost;

    @Value("${amount.freeShipping}")
    Double amountFreeShipping;

    private final SimpMessagingTemplate messagingTemplate;

    public InvoiceService(SimpMessagingTemplate messagingTemplate) {
        this.messagingTemplate = messagingTemplate;
    }

    @Transactional
    public Result<Invoice> createInvoice(HttpSession session, HttpServletRequest request, String fullName, String email, String phone, String province,
                                         String ward, String addressDetail, String voucher, String note, List<Long> detailIds){
        List<CartResponse> cartResponse = cartService.myCartCheckout(session, detailIds);
        Result<?> check = validateCheckoutForm(fullName, email, phone, province, ward, addressDetail, voucher, cartResponse);
        if(check.isSuccess() == false){
            return new Result<>(false, null, check.getMessage());
        }
        // tạo đơn hàng
        User user = userUtils.getUserWithAuthority();

        // Tạo invoice
        Invoice invoice = new Invoice();
        invoice.setFullName(fullName);
        invoice.setPhone(phone);
        invoice.setAddressDetail(addressDetail);
        Double totalCart = 0D;
        for(CartResponse c : cartResponse){
            totalCart += c.getProduct().getPrice() * c.getQuantity();
        }
        invoice.setTotalAmount(totalCart);
        invoice.setCreatedDate(LocalDateTime.now());
        invoice.setNote(note);
        invoice.setPayType(PayType.COD);
        invoice.setWeight(cartService.getWeightCart(session, cartResponse));
        invoice.setProvinceCode(province);
        invoice.setWardCode(ward);
        invoice.setEmail(email);
        invoice.setInvoiceType(InvoiceType.ONLINE);
        invoice.setInvoiceStatus(InvoiceStatus.DANG_CHO_VAN_CHUYEN);
        Optional<Wards> wards = wardRepository.findById(ward);
        if(wards.isPresent()){
            invoice.setWardName(wards.get().getName());
            invoice.setProvinceName(wards.get().getProvinceName());
        }
        if(email != null){
            invoice.setEmail(email);
        }
        else{
            if(user != null){
                invoice.setEmail(user.getEmail());
            }
        }
        invoice.setUserId(user == null ? null : user.getId());
        invoice.setShipCost(shipCost);
        if(invoice.getTotalAmount() >= amountFreeShipping){
            invoice.setShipCost(0D);
        }
        invoice.setIpAddress(getIp(request));

        if (voucher != null && !voucher.isBlank()) {
            Optional<Voucher> v = voucherRepository.findByCode(voucher);
            if(v.isPresent()){
                invoice.setVoucherCode(v.get().getCode());
                invoice.setDiscount(v.get().getDiscount().doubleValue());
            }
        }

        invoice = invoiceRepository.save(invoice);

        List<InvoiceDetail> invoiceDetails = new ArrayList<>();
        for (CartResponse c : cartResponse) {
            // Lock row ProductDetail
            Product product = c.getProduct();
            if (product.getStock() < c.getQuantity()) {
                // roleback lại sẽ xóa invoice tạo bên trên
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                if(product.getStock() == 0){
                    return new Result<>(false,null,"Xin lỗi bạn! "+c.getProduct().getName() +" đã hết hàng");
                }
                else if(product.getStock() < c.getQuantity()){
                    return new Result<>(false,null,"Xin lỗi bạn! "+c.getProduct().getName()+" chỉ còn "+product.getStock()+" sản phẩm");
                }
            }

            // Trừ stock
            product.setStock(product.getStock() - c.getQuantity());
            productRepository.save(product);
            Double price = product.getPrice();
            DiscountProduct discountProduct = discountProductRepository.findActiveDiscount(c.getProduct().getId(), LocalDateTime.now());
            if(discountProduct != null){
                price = discountProductService.calculatePrice(c.getProduct(), discountProduct);
            }
            // Tạo invoice detail
            InvoiceDetail detail = new InvoiceDetail();
            detail.setQuantity(c.getQuantity());
            detail.setPrice(price);
            detail.setProduct(c.getProduct());
            detail.setInvoice(invoice);
            invoiceDetails.add(detail);
        }
        invoiceDetailRepository.saveAll(invoiceDetails);

        for (InvoiceDetail i : invoiceDetails){
            i.getProduct().setSold(i.getProduct().getSold() + i.getQuantity());
            productRepository.save(i.getProduct());
        }

        String date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String random = UUID.randomUUID().toString().substring(0, 3).toUpperCase(); // 6 ký tự
        invoice.setCode("INV-" + date + "-" + random + "-" + invoice.getId());
        invoice.setToken(UUID.randomUUID().toString()+"-"+invoice.getId().toString());
        invoiceRepository.save(invoice);

        emailInvoice.buildOrderSuccessEmail(invoice, invoiceDetails);
        HistoryInvoiceStatus historyInvoiceStatus = new HistoryInvoiceStatus(null, invoice, invoice.getInvoiceStatus(), LocalDateTime.now(), "",user==null?null:user.getId(),"","","");
        historyInvoiceStatusRepository.save(historyInvoiceStatus);

        NumberFormat vnFormat = NumberFormat.getInstance(new Locale("vi", "VN"));

        messagingTemplate.convertAndSend("/topic/order", invoiceRepository.donHangMoi());
        List<OrderStatusCount> list = new ArrayList<>();
        list.add(new OrderStatusCount(invoice.getInvoiceStatus(), invoiceRepository.countByStatus(invoice.getInvoiceStatus())));
        messagingTemplate.convertAndSend("/topic/count-order", list);

        // Xóa các sản phẩm vừa đặt hàng khỏi giỏ hàng
        for (CartResponse c : cartResponse) {
            cartService.deleteCart(session, c.getProduct().getId());
        }

        return new Result<>(true, invoice, "Tạo đơn hàng thành công");
    }


    public Result<?> createInvoiceSession(HttpSession session, HttpServletRequest request, String fullName, String email, String phone, String province, String ward, String addressDetail, String voucher, String note, List<Long> detailIds) {
        List<CartResponse> cartResponse = cartService.myCartCheckout(session, detailIds);
        Result<?> check = validateCheckoutForm(fullName, email, phone, province, ward, addressDetail, voucher, cartResponse);
        if(check.isSuccess() == false){
            return new Result<>(false, null, check.getMessage());
        }
        // tạo đơn hàng
        User user = userUtils.getUserWithAuthority();
        // Tạo invoice
        Invoice invoice = new Invoice();
        invoice.setFullName(fullName);
        invoice.setPhone(phone);
        invoice.setAddressDetail(addressDetail);
        Double totalCart = 0D;
        for(CartResponse c : cartResponse){
            totalCart += c.getProduct().getPrice() * c.getQuantity();
        }
        invoice.setTotalAmount(totalCart);
        invoice.setCreatedDate(LocalDateTime.now());
        invoice.setNote(note);
        invoice.setPayType(PayType.VNPAY);
        invoice.setWeight(cartService.getWeightCart(session, cartResponse));
        invoice.setProvinceCode(province);
        invoice.setWardCode(ward);
        invoice.setEmail(email);
        invoice.setInvoiceType(InvoiceType.ONLINE);
        invoice.setInvoiceStatus(InvoiceStatus.DANG_CHO_VAN_CHUYEN);
        Optional<Wards> wards = wardRepository.findById(ward);
        if(wards.isPresent()){
            invoice.setWardName(wards.get().getName());
            invoice.setProvinceName(wards.get().getProvinceName());
        }
        if(email != null){
            invoice.setEmail(email);
        }
        else{
            if(user != null){
                invoice.setEmail(user.getEmail());
            }
        }
        invoice.setUserId(user == null ? null : user.getId());
        invoice.setShipCost(shipCost);
        if(invoice.getTotalAmount() >= amountFreeShipping){
            invoice.setShipCost(0D);
        }
        invoice.setIpAddress(getIp(request));

        if (voucher != null && !voucher.isBlank()) {
            Optional<Voucher> v = voucherRepository.findByCode(voucher);
            if(v.isPresent()){
                invoice.setVoucherCode(v.get().getCode());
                invoice.setDiscount(v.get().getDiscount().doubleValue());
            }
        }

        List<InvoiceDetail> invoiceDetails = new ArrayList<>();
        for (CartResponse c : cartResponse) {
            // Lock row ProductDetail
            Product product = c.getProduct();
            if (product.getStock() < c.getQuantity()) {
                // roleback lại sẽ xóa invoice tạo bên trên
                TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
                if(product.getStock() == 0){
                    return new Result<>(false,null,"Xin lỗi bạn! "+c.getProduct().getName() +" đã hết hàng");
                }
                else if(product.getStock() < c.getQuantity()){
                    return new Result<>(false,null,"Xin lỗi bạn! "+c.getProduct().getName()+" chỉ còn "+product.getStock()+" sản phẩm");
                }
            }

            // Tạo invoice detail
            InvoiceDetail detail = new InvoiceDetail();
            detail.setQuantity(c.getQuantity());
            detail.setPrice(c.getProduct().getPrice());
            detail.setProduct(c.getProduct());
            detail.setInvoice(invoice);
            invoiceDetails.add(detail);
        }
        session.setAttribute(TypeSystem.invoiceWait, invoice);
        session.setAttribute(TypeSystem.invoiceDetailWait, invoiceDetails);

        return new Result<>(true, invoice, "Tạo đơn hàng chờ thành công");
    }

    public Result<?> checkVnpay(HttpServletRequest request, HttpSession session, String vnpOrderInfo){
        User user = userUtils.getUserWithAuthority();
        if(historyPayRepository.findByOrderIdAndRequestId(vnpOrderInfo, vnpOrderInfo).isPresent()){
            return new Result<>(false, null, "Đơn hàng đã được thanh toán");
        }
        int paymentStatus = vnPayService.orderReturn(request);
        if(paymentStatus != 1){
            return new Result<>(false, null, "Bạn chưa hoàn thành thanh toán");
        }

        Invoice invoice = (Invoice) session.getAttribute(TypeSystem.invoiceWait);

        List<InvoiceDetail> invoiceDetails = (List<InvoiceDetail>) session.getAttribute(TypeSystem.invoiceDetailWait);

        invoiceRepository.save(invoice);
        for(InvoiceDetail ivd : invoiceDetails){
            ivd.setInvoice(invoice);
            ivd.getProduct().setStock(ivd.getProduct().getStock() - ivd.getQuantity());
            ivd.getProduct().setSold(ivd.getProduct().getSold() + ivd.getQuantity());
            productRepository.save(ivd.getProduct());
        }
        invoiceDetailRepository.saveAll(invoiceDetails);

        String date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE);
        String random = UUID.randomUUID().toString().substring(0, 3).toUpperCase(); // 6 ký tự
        invoice.setCode("INV-" + date + "-" + random + "-" + invoice.getId());
        invoice.setToken(UUID.randomUUID().toString()+"-"+invoice.getId().toString());
        invoiceRepository.save(invoice);

        emailInvoice.buildOrderSuccessEmail(invoice, invoiceDetails);
        HistoryInvoiceStatus historyInvoiceStatus = new HistoryInvoiceStatus(null, invoice, invoice.getInvoiceStatus(), LocalDateTime.now(), "",user==null?null:user.getId(),"","","");
        historyInvoiceStatusRepository.save(historyInvoiceStatus);

        NumberFormat vnFormat = NumberFormat.getInstance(new Locale("vi", "VN"));

        messagingTemplate.convertAndSend("/topic/order", invoiceRepository.donHangMoi());
        List<OrderStatusCount> list = new ArrayList<>();
        list.add(new OrderStatusCount(invoice.getInvoiceStatus(), invoiceRepository.countByStatus(invoice.getInvoiceStatus())));
        messagingTemplate.convertAndSend("/topic/count-order", list);

        // Xóa các sản phẩm vừa đặt hàng khỏi giỏ hàng
        for (InvoiceDetail ivd : invoiceDetails) {
            cartService.deleteCart(session, ivd.getProduct().getId());
        }

        return new Result<>(true, invoice, "Tạo đơn hàng thành công");
    }

    public Result<?> validateCheckoutForm(
            String fullName,
            String email,
            String phone,
            String province,
            String ward,
            String addressDetail,
            String voucher,
            List<CartResponse> cartResponse
    ) {
        if(cartResponse.size() < 1){
            return new Result<>(false,null,"Bạn chưa có sản phẩm nào trong giỏ hàng");
        }
        String phoneRegex = "^(03|05|07|08|09)\\d{8}$";
        if (fullName == null || fullName.trim().length() < 2) {
            return new Result<>(false,null,"Vui lòng nhập họ tên hợp lệ");
        }
        else if (email == null || email.trim().isEmpty()) {
            return new Result<>(false, null, "Vui lòng nhập email để nhận xác nhận đơn hàng");
        }
        else if (!email.trim().matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            return new Result<>(false, null, "Email không hợp lệ");
        }
        else if (phone == null || !phone.matches(phoneRegex)) {
            return new Result<>(false,null,"Số điện thoại không hợp lệ (phải là 10 số, đầu 03/05/07/08/09)");
        }

        else if (addressDetail == null || addressDetail.trim().length() < 10) {
            return new Result<>(false,null,"Địa chỉ quá ngắn, vui lòng nhập đầy đủ");
        }

        else if (province == null || province.trim().isEmpty()) {
            return new Result<>(false,null,"Vui lòng chọn tỉnh/thành phố");
        }

        else if (ward == null || ward.trim().isEmpty()) {
            return new Result<>(false,null,"Vui lòng chọn xã/phường");
        }
        Optional<Wards> wardsOptional = wardRepository.findById(ward);
        if(wardsOptional.isEmpty()){
            return new Result<>(false,null,"Xã bạn chọn không tồn tại");
        }
        else if(!wardsOptional.get().getProvinceCode().equals(province)){
            return new Result<>(false,null,"Tỉnh bạn chọn không tồn tại");
        }
        else if(voucher != null && !voucher.isBlank()){
            Double totalAmount = 0D;
            for(CartResponse c : cartResponse){
                totalAmount += c.getProduct().getPrice() * c.getQuantity();
            }
            Optional<Voucher> voucherOptional = voucherRepository.findByCode(voucher);
            if(voucherOptional.isEmpty()){
                return new Result<>(false,null,"Voucher không tồn tại");
            }
            else if(voucherOptional.get().getBlock() != null && voucherOptional.get().getBlock() == true){
                return new Result<>(false,null,"Voucher đã hết hạn sử dụng");
            }
            else if(totalAmount < voucherOptional.get().getMinAmount()){
                Double missingAmount = voucherOptional.get().getMinAmount() - totalAmount;
                NumberFormat vnFormat = NumberFormat.getInstance(new Locale("vi", "VN"));
                String formattedAmount = vnFormat.format(missingAmount) + " ₫";
                return new Result<>(false, null, "Hãy mua thêm " + formattedAmount + " để sử dụng voucher này");
            }
        }
        for(CartResponse c : cartResponse){
            if(c.getQuantity() == 0){
                return new Result<>(false,null,c.getProduct().getName()+" phải > 0");
            }
            else if(c.getProduct().getActive() != null && c.getProduct().getActive() == false){
                return new Result<>(false,null,"Xin lỗi bạn! "+c.getProduct().getName()+" đang tạm dừng bán");
            }
            else if(c.getProduct().getStock() == 0){
                return new Result<>(false,null,"Xin lỗi bạn! "+c.getProduct().getName()+" đã hết hàng");
            }
            else if(c.getProduct().getStock() < c.getQuantity()){
                return new Result<>(false,null,"Xin lỗi bạn! "+c.getProduct()+" chỉ còn "+c.getProduct().getStock()+" sản phẩm");
            }
        }
        return new Result<>(true,null,"Thông tin hợp lệ");
    }
    public String getIp(HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getHeader("WL-Proxy-Client-IP");
        }
        if (ip == null || ip.isEmpty() || "unknown".equalsIgnoreCase(ip)) {
            ip = request.getRemoteAddr();
        }
        return ip;
    }

    public Result<Invoice> findInvoiceByCode(String code) {
        Optional<Invoice> invoice = invoiceRepository.findByCode(code);
        if(invoice.isPresent()){
            return new Result<>(true, invoice.get(),"");
        }
        return new Result<>(false, null,"Không tìm thấy đơn hàng nào");
    }

    public List<InvoiceDetail> getDetailByInvoiceId(Long id) {
        List<InvoiceDetail> invoiceDetails = invoiceDetailRepository.findByInvoiceId(id);
        return invoiceDetails;
    }

    public Result<Invoice> findInvoiceByCodeAndToken(String code, String token) {
        Optional<Invoice> invoice = invoiceRepository.findByCodeAndToken(code, token);
        if(invoice.isPresent()){
            return new Result<>(true, invoice.get(),"");
        }
        return new Result<>(false, null,"Không tìm thấy đơn hàng nào");
    }

    public Result<Invoice> findById(Long id) {
        Optional<Invoice> invoice = invoiceRepository.findById(id);
        if(invoice.isPresent()){
            return new Result<>(true, invoice.get(),"");
        }
        return new Result<>(false, null,"Không tìm thấy đơn hàng nào");
    }

    public List<StatusDto> toDtoList() {
        List<InvoiceStatus> invoiceStatuses = Arrays.stream(InvoiceStatus.values()).toList();
        List<OrderCountByStatus> orderCountByStatuses = invoiceRepository.countOrdersByStatuses(invoiceStatuses);

        return Arrays.stream(InvoiceStatus.values())
                .map(status -> {
                    StatusDto dto = new StatusDto();
                    dto.setName(status.name());
                    dto.setLabel(status.getLabel());
                    dto.setQuantity(0L);
                    for(OrderCountByStatus o : orderCountByStatuses){
                        if(o.getStatus().equals(status)){
                            dto.setQuantity(o.getOrderCount() == null ? 0 : o.getOrderCount());
                            orderCountByStatuses.remove(o);
                            break;
                        }
                    }
                    return dto;
                })
                .collect(Collectors.toList());
    }

    public Page<Invoice> searchFull(InvoiceRequest request, Pageable pageable){
        InvoiceSpecification invoiceSpecification = new InvoiceSpecification(request.getInvoiceStatus(), request.getFrom(), request.getTo(), request.getSearch());
        Page<Invoice> page = invoiceRepository.findAll(invoiceSpecification, pageable);
        return page;
    }

    public HistoryResponse getHistoryById(Long invoiceId){
        Optional<Invoice> invoice = invoiceRepository.findById(invoiceId);
        if(invoice.isEmpty()){
            return null;
        }
        List<HistoryInvoiceStatus> historyInvoiceStatuses = historyInvoiceStatusRepository.findByInvoice(invoiceId);
        HistoryResponse historyResponse = new HistoryResponse();
        historyResponse.setInvoice(invoice.get());
        historyResponse.setHistoryInvoiceStatuses(historyInvoiceStatuses);
        historyResponse.setActiveStatus();
        return historyResponse;
    }

    public Result<?> changeStatus(Long id, InvoiceStatus newStatus) {
        Optional<Invoice> invoiceOpt = invoiceRepository.findById(id);
        if (invoiceOpt.isEmpty()) {
            return new Result<>(false, null, "Không tìm thấy đơn hàng");
        }

        Invoice invoice = invoiceOpt.get();

        InvoiceStatus currentStatus = invoice.getInvoiceStatus();

        Map<InvoiceStatus, List<InvoiceStatus>> available = StatusAvailable.available;
        List<InvoiceStatus> nextStatuses = available.getOrDefault(currentStatus, List.of());

        if (!nextStatuses.contains(newStatus)) {
            String allowed = nextStatuses.isEmpty()
                    ? "Không thể chuyển sang bất kỳ trạng thái nào khác"
                    : "Chỉ có thể chuyển sang: " +
                    nextStatuses.stream().map(Enum::name).toList();
            return new Result<>(false, invoice,
                    "Không thể cập nhật từ " + currentStatus.name() + " sang " + newStatus.name() + ". " + allowed);
        }

        // Nếu hợp lệ thì cập nhật
        invoice.setInvoiceStatus(newStatus);
        invoiceRepository.save(invoice);

        HistoryInvoiceStatus historyInvoiceStatus = new HistoryInvoiceStatus();
        historyInvoiceStatus.setInvoice(invoice);
        historyInvoiceStatus.setInvoiceStatus(invoice.getInvoiceStatus());
        historyInvoiceStatus.setCreatedDate(LocalDateTime.now());
        User user = userUtils.getUserWithAuthority();
        historyInvoiceStatus.setEmail(user.getEmail());
        historyInvoiceStatus.setFullName(user.getFullName());
        historyInvoiceStatus.setCreatedBy(user.getFullName());
        historyInvoiceStatus.setUserId(user.getId());
        historyInvoiceStatusRepository.save(historyInvoiceStatus);

        messagingTemplate.convertAndSend("/topic/order", invoiceRepository.donHangMoi());
        List<OrderStatusCount> list = new ArrayList<>();
        list.add(new OrderStatusCount(currentStatus, invoiceRepository.countByStatus(currentStatus)));
        list.add(new OrderStatusCount(newStatus, invoiceRepository.countByStatus(newStatus)));
        messagingTemplate.convertAndSend("/topic/count-order", list);

        return new Result<>(true, list, "Đã cập nhật trạng thái đơn hàng");
    }

    public List<Invoice> findByUserId(Long id) {
        List<Invoice> invoices = invoiceRepository.findByUserId(id);
        return invoices;
    }

    public List<InvoiceUserResponse> findInvoiceByUserId(Long id) {
        // 1. Lấy danh sách hóa đơn
        List<Invoice> invoices = invoiceRepository.findByUserId(id);
        if (invoices.isEmpty()) {
            return new ArrayList<>();
        }

        // 2. Thu thập ID để query 1 lần duy nhất (Batch Fetch)
        List<Long> idInvoices = invoices.stream()
                .map(Invoice::getId)
                .toList();

        List<InvoiceDetail> invoiceDetails = invoiceDetailRepository.findAllByInvoiceId(idInvoices);

        // 3. Gom nhóm: Quan trọng là gom theo ID (Long) để khớp với bước Build Response
        Map<Long, List<InvoiceDetail>> detailMap = invoiceDetails.stream()
                .collect(Collectors.groupingBy(d -> d.getInvoice().getId()));

        // 4. Map sang DTO sử dụng Stream cho gọn
        return invoices.stream().map(invoice -> {
            InvoiceUserResponse response = new InvoiceUserResponse();
            response.setInvoice(invoice);
            // Tránh null bằng getOrDefault
            response.setInvoiceDetails(detailMap.getOrDefault(invoice.getId(), new ArrayList<>()));
            return response;
        }).toList();
    }

    public Page<CustomerSummary> getCustomers(
            String search,
            InvoiceStatus status,
            InvoiceType type,
            LocalDate from,
            LocalDate to,
            Pageable pageable
    ) {
        LocalDateTime fromDateTime = (from != null) ? from.atStartOfDay() : null;
        LocalDateTime toDateTime = (to != null) ? to.atTime(23, 59, 59) : null;
        return invoiceRepository.findCustomerSummary(search, status, type, fromDateTime, toDateTime, pageable);
    }

}