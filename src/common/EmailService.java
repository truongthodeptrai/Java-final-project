package common;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Properties;

/**
 * Dịch vụ gửi email thực qua giao thức SMTP (Jakarta Mail) dựa trên cấu hình trong {@link ConfigManager}.
 *
 * <p>Hỗ trợ đầy đủ STARTTLS (cổng 587 — mặc định cho Gmail với App Password) và SSL/TLS (cổng 465),
 * mã hóa tiêu đề và nội dung tiếng Việt chuẩn UTF-8. Phục vụ chức năng Quên mật khẩu (U3) và thông báo hệ thống.
 *
 * <p><b>Lưu ý Swing:</b> Luôn gọi các phương thức trong lớp này từ {@code SwingWorker} hoặc luồng nền
 * để tránh làm treo giao diện (EDT).
 */
public final class EmailService {

    private static final String SENDER_DISPLAY_NAME = "ChatConnect Support";
    private static final String SMTP_TIMEOUT_MS = "15000";

    private EmailService() {
        // Utility class
    }

    /**
     * Gửi email chứa mật khẩu mới cho người dùng khi thực hiện chức năng Quên mật khẩu (U3).
     *
     * @param recipientEmail địa chỉ email người nhận.
     * @param username       tên đăng nhập của người dùng (có thể {@code null} nếu không cần hiển thị riêng).
     * @param newPassword    mật khẩu ngẫu nhiên mới đã được cập nhật vào cơ sở dữ liệu.
     * @throws MessagingException       nếu kết nối SMTP thất bại, sai thông tin đăng nhập hoặc email không hợp lệ.
     * @throws IllegalArgumentException nếu địa chỉ email hoặc mật khẩu mới rỗng.
     * @throws IllegalStateException    nếu chưa cấu hình thông tin {@code mail.*} trong {@code config.properties}.
     */
    public static void sendPasswordResetEmail(String recipientEmail, String username, String newPassword)
            throws MessagingException {
        if (recipientEmail == null || recipientEmail.isBlank()) {
            throw new IllegalArgumentException("Địa chỉ email người nhận không được để trống.");
        }
        if (newPassword == null || newPassword.isEmpty()) {
            throw new IllegalArgumentException("Mật khẩu mới không được để trống.");
        }

        String safeUser = (username != null && !username.isBlank()) ? escapeHtml(username.trim()) : "Quý khách";
        String safePassword = escapeHtml(newPassword);

        String subject = "[ChatConnect] Khởi tạo lại mật khẩu tài khoản";
        String htmlBody = "<div style=\"font-family: 'Segoe UI', Arial, sans-serif; max-width: 560px; margin: 0 auto; "
                + "padding: 24px; border: 1px solid #e2e8f0; border-radius: 10px; color: #1e293b;\">"
                + "<h2 style=\"color: #2563eb; margin-top: 0;\">ChatConnect — Khởi tạo lại mật khẩu</h2>"
                + "<p>Xin chào <strong>" + safeUser + "</strong>,</p>"
                + "<p>Hệ thống vừa tiếp nhận yêu cầu khởi tạo lại mật khẩu cho tài khoản ChatConnect của bạn. "
                + "Dưới đây là mật khẩu tạm thời mới của bạn:</p>"
                + "<div style=\"background: #f1f5f9; border: 1px dashed #2563eb; border-radius: 8px; "
                + "padding: 14px 18px; text-align: center; margin: 18px 0;\">"
                + "<span style=\"font-family: Consolas, monospace; font-size: 20px; font-weight: bold; "
                + "letter-spacing: 1px; color: #0f172a;\">" + safePassword + "</span>"
                + "</div>"
                + "<p>Vui lòng đăng nhập bằng mật khẩu này và <strong>đổi mật khẩu ngay</strong> trong mục "
                + "<em>Đổi mật khẩu</em> để đảm bảo an toàn cho tài khoản.</p>"
                + "<p style=\"color: #64748b; font-size: 12px; margin-top: 24px; border-top: 1px solid #e2e8f0; padding-top: 12px;\">"
                + "Email này được gửi tự động từ hệ thống ChatConnect. Nếu bạn không thực hiện yêu cầu này, "
                + "vui lòng liên hệ quản trị viên ngay lập tức.</p>"
                + "</div>";

        sendEmail(recipientEmail.trim(), subject, htmlBody, true);
    }

    /**
     * Phiên bản rút gọn gửi email đặt lại mật khẩu khi không truyền tên đăng nhập.
     *
     * @param recipientEmail địa chỉ email người nhận.
     * @param newPassword    mật khẩu mới.
     * @throws MessagingException nếu gửi email thất bại.
     */
    public static void sendPasswordResetEmail(String recipientEmail, String newPassword)
            throws MessagingException {
        sendPasswordResetEmail(recipientEmail, null, newPassword);
    }

    /**
     * Gửi email tổng quát qua SMTP bằng thông số trong {@code config.properties}.
     *
     * @param recipientEmail địa chỉ email người nhận.
     * @param subject        tiêu đề email (hỗ trợ tiếng Việt UTF-8).
     * @param body           nội dung email.
     * @param isHtml         {@code true} nếu nội dung là HTML; {@code false} nếu là văn bản thuần.
     * @throws MessagingException    nếu có lỗi SMTP khi gửi thư.
     * @throws IllegalStateException nếu {@code config.properties} chưa cấu hình tài khoản SMTP hợp lệ.
     */
    public static void sendEmail(String recipientEmail, String subject, String body, boolean isHtml)
            throws MessagingException {
        if (!ConfigManager.isMailConfigured()) {
            throw new IllegalStateException(
                    "Chưa cấu hình đầy đủ SMTP (mail.host, mail.user, mail.password) trong config.properties.");
        }
        if (recipientEmail == null || recipientEmail.isBlank()) {
            throw new IllegalArgumentException("Địa chỉ email người nhận không hợp lệ.");
        }

        String host = ConfigManager.getMailHost();
        int port = ConfigManager.getMailPort();
        String username = ConfigManager.getMailUser();
        String password = ConfigManager.getMailPassword();

        Properties props = new Properties();
        props.put("mail.smtp.auth", "true");
        props.put("mail.smtp.host", host);
        props.put("mail.smtp.port", String.valueOf(port));
        props.put("mail.smtp.connectiontimeout", SMTP_TIMEOUT_MS);
        props.put("mail.smtp.timeout", SMTP_TIMEOUT_MS);
        props.put("mail.smtp.writetimeout", SMTP_TIMEOUT_MS);
        props.put("mail.smtp.ssl.protocols", "TLSv1.2 TLSv1.3");
        props.put("mail.smtp.ssl.trust", host);

        if (port == 465) {
            props.put("mail.smtp.ssl.enable", "true");
        } else {
            // Mặc định cổng 587 dùng STARTTLS (chuẩn Gmail)
            props.put("mail.smtp.starttls.enable", "true");
            props.put("mail.smtp.starttls.required", "true");
        }

        Session session = Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(username, password);
            }
        });

        MimeMessage message = new MimeMessage(session);
        try {
            message.setFrom(new InternetAddress(username, SENDER_DISPLAY_NAME, StandardCharsets.UTF_8.name()));
        } catch (UnsupportedEncodingException e) {
            message.setFrom(new InternetAddress(username));
        }

        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(recipientEmail.trim(), false));
        message.setSubject(subject, StandardCharsets.UTF_8.name());
        message.setSentDate(new Date());

        if (isHtml) {
            message.setContent(body, "text/html; charset=UTF-8");
        } else {
            message.setText(body, StandardCharsets.UTF_8.name());
        }

        Transport.send(message);
    }

    private static String escapeHtml(String input) {
        if (input == null) {
            return "";
        }
        return input.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
