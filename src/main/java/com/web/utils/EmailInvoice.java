package com.web.utils;

import com.web.entity.Invoice;
import com.web.entity.InvoiceDetail;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

@Service
public class EmailInvoice {

    @Autowired
    private MailService mailService;

    @Value("${brand.name}")
    private String brandName;

    @Value("${brand.phone}")
    private String brandPhone;

    @Value("${brand.email}")
    private String brandEmail;

    @Value("${logo.url}")
    private String logoUrl;

    @Value("${support.url}")
    private String supportUrl;

    @Value("${app.base-url}")
    private String baseUrl;

    public void buildOrderSuccessEmail(Invoice invoice, List<InvoiceDetail> details) {
        if (invoice.getEmail() == null || invoice.getEmail().trim().isEmpty()) {
            return;
        }

        NumberFormat vnFormat = NumberFormat.getInstance(new Locale("vi", "VN"));
        StringBuilder productRows = new StringBuilder();

        for (InvoiceDetail d : details) {
            String productName = d.getProduct().getName();
            String price      = vnFormat.format(d.getPrice()) + " ₫";
            String totalRow   = vnFormat.format(d.getPrice() * d.getQuantity()) + " ₫";
            productRows.append("<tr>")
                    .append("<td style='padding:8px;border:1px solid #eee;font-size:13px;'>").append(productName).append("</td>")
                    .append("<td style='padding:8px;border:1px solid #eee;font-size:13px;text-align:center;'>").append(d.getQuantity()).append("</td>")
                    .append("<td style='padding:8px;border:1px solid #eee;font-size:13px;'>").append(price).append("</td>")
                    .append("<td style='padding:8px;border:1px solid #eee;font-size:13px;font-weight:bold;'>").append(totalRow).append("</td>")
                    .append("</tr>");
        }

        String discountRow = "";
        if (invoice.getDiscount() != null && invoice.getDiscount() > 0) {
            discountRow = "<tr><td colspan='3' style='text-align:right;padding:6px;'>Giảm giá (Voucher " + invoice.getVoucherCode() + "):</td>"
                    + "<td style='padding:6px;color:#e74c3c;font-weight:bold;'>-" + vnFormat.format(invoice.getDiscount()) + " ₫</td></tr>";
        }

        String shipCostText = (invoice.getShipCost() != null && invoice.getShipCost() > 0)
                ? vnFormat.format(invoice.getShipCost()) + " ₫" : "Miễn phí";

        double total = invoice.getTotalAmount()
                - (invoice.getDiscount() == null ? 0 : invoice.getDiscount())
                + (invoice.getShipCost()  == null ? 0 : invoice.getShipCost());

        String formattedDate = invoice.getCreatedDate()
                .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));

        String orderLink = baseUrl + "/success-order/" + invoice.getCode() + "?token=" + invoice.getToken();

        String html = "<!DOCTYPE html><html lang='vi'><head><meta charset='UTF-8'>"
                + "<title>Xác nhận đơn hàng - " + brandName + "</title></head>"
                + "<body style='margin:0;padding:0;background:#f4f6f8;"
                + "font-family:-apple-system,BlinkMacSystemFont,Segoe UI,Roboto,Arial;'>"
                + "<table width='100%' cellpadding='0' cellspacing='0'><tr><td align='center'>"
                + "<table style='background:#fff;max-width:640px;margin:24px auto;"
                + "border-radius:12px;overflow:hidden;box-shadow:0 4px 20px rgba(0,0,0,0.08);'>"

                // Header
                + "<tr><td style='background:#ff6600;padding:24px;text-align:center;'>"
                + "<img src='" + logoUrl + "' alt='" + brandName + "' width='56' height='56'"
                + " style='border-radius:10px;margin-bottom:10px;'><br>"
                + "<span style='font-size:20px;font-weight:700;color:#fff;'>🎉 Đặt hàng thành công!</span><br>"
                + "<span style='font-size:13px;color:rgba(255,255,255,0.85);'>Cảm ơn bạn đã mua sắm tại <strong>" + brandName + "</strong></span>"
                + "</td></tr>"

                // Customer info
                + "<tr><td style='padding:24px;'>"
                + "<div style='font-size:15px;font-weight:700;color:#ff6600;margin-bottom:10px;'>Thông tin khách hàng</div>"
                + "<table width='100%' style='font-size:13px;border-collapse:collapse;'>"
                + "<tr><td style='padding:5px 0;color:#666;width:130px;'>👤 Họ tên:</td><td style='padding:5px 0;'>" + invoice.getFullName() + "</td></tr>"
                + "<tr><td style='padding:5px 0;color:#666;'>📧 Email:</td><td style='padding:5px 0;'>" + invoice.getEmail() + "</td></tr>"
                + "<tr><td style='padding:5px 0;color:#666;'>📱 SĐT:</td><td style='padding:5px 0;'>" + invoice.getPhone() + "</td></tr>"
                + "<tr><td style='padding:5px 0;color:#666;'>📍 Địa chỉ:</td><td style='padding:5px 0;'>"
                + invoice.getAddressDetail() + ", " + invoice.getWardName() + ", " + invoice.getProvinceName() + "</td></tr>"
                + "</table>"

                // Order info
                + "<div style='font-size:15px;font-weight:700;color:#ff6600;margin:20px 0 10px;'>Thông tin đơn hàng</div>"
                + "<table width='100%' style='font-size:13px;border-collapse:collapse;'>"
                + "<tr><td style='padding:5px 0;color:#666;width:160px;'>Mã đơn hàng:</td><td style='padding:5px 0;font-weight:700;'>" + invoice.getCode() + "</td></tr>"
                + "<tr><td style='padding:5px 0;color:#666;'>Ngày đặt:</td><td style='padding:5px 0;'>" + formattedDate + "</td></tr>"
                + "<tr><td style='padding:5px 0;color:#666;'>Phương thức TT:</td><td style='padding:5px 0;'>" + invoice.getPayType().name() + "</td></tr>"
                + "</table>"

                // Products
                + "<div style='font-size:15px;font-weight:700;color:#ff6600;margin:20px 0 10px;'>Chi tiết sản phẩm</div>"
                + "<table width='100%' style='border-collapse:collapse;'>"
                + "<thead><tr style='background:#f7f7f7;'>"
                + "<th style='padding:8px;border:1px solid #eee;text-align:left;font-size:13px;'>Sản phẩm</th>"
                + "<th style='padding:8px;border:1px solid #eee;font-size:13px;'>SL</th>"
                + "<th style='padding:8px;border:1px solid #eee;font-size:13px;'>Đơn giá</th>"
                + "<th style='padding:8px;border:1px solid #eee;font-size:13px;'>Thành tiền</th>"
                + "</tr></thead><tbody>" + productRows + "</tbody>"
                + "<tfoot>"
                + "<tr><td colspan='3' style='text-align:right;padding:6px;'>Tạm tính:</td>"
                + "<td style='padding:6px;'>" + vnFormat.format(invoice.getTotalAmount()) + " ₫</td></tr>"
                + discountRow
                + "<tr><td colspan='3' style='text-align:right;padding:6px;'>Phí vận chuyển:</td>"
                + "<td style='padding:6px;'>" + shipCostText + "</td></tr>"
                + "<tr style='background:#fff8f0;'><td colspan='3' style='text-align:right;padding:8px;font-weight:700;'>Tổng thanh toán:</td>"
                + "<td style='padding:8px;font-weight:700;color:#e74c3c;font-size:15px;'>" + vnFormat.format(total) + " ₫</td></tr>"
                + "</tfoot></table>"

                // CTA button
                + "<div style='text-align:center;margin-top:20px;'>"
                + "<a href='" + orderLink + "' style='display:inline-block;padding:12px 28px;"
                + "background:#ff6600;color:#fff;text-decoration:none;border-radius:8px;"
                + "font-size:14px;font-weight:600;'>Xem chi tiết đơn hàng</a>"
                + "</div></td></tr>"

                // Footer
                + "<tr><td style='background:#fafafa;padding:16px 24px;text-align:center;"
                + "font-size:12px;color:#999;border-top:1px solid #eee;'>"
                + "<div>" + brandName + " | " + brandPhone + " | " + brandEmail + "</div>"
                + "<div style='margin-top:6px;'>© 2025 " + brandName + ". Email này được gửi tự động, vui lòng không trả lời.</div>"
                + "</td></tr>"
                + "</table></td></tr></table></body></html>";

        mailService.sendEmail(invoice.getEmail(), "Đặt hàng thành công - " + brandName, html, false, true);
    }
}