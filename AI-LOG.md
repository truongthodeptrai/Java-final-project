# AI-LOG.md — NHẬT KÝ SỬ DỤNG AI TRONG DỰ ÁN CHATCONNECT

> **Môn học:** Lập trình ứng dụng Java — ĐH KHTN, ĐHQG-HCM  
> **Dự án:** Hệ thống Chat trực tuyến **ChatConnect**

---

## Phần 1: Nhật ký sử dụng AI — Nguyễn Thành Tuân (MSSV: 24127579)

### 21/11/2026 - Dựng giao diện Java Swing cho 12 chức năng User & README.md
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Thiết kế giao diện phân hệ Người dùng (User) bằng Java Swing/AWT theo phong cách hiện đại (Modern Flat & Rounded UI) đáp ứng đầy đủ 12 nhóm chức năng trong `Final Project.pdf` (đăng nhập, đăng ký, quên mật khẩu, hồ sơ, đổi mật khẩu, bố cục chat 3 cột, 5 tab quản lý bạn bè/online/lời mời/tìm kiếm, khung chat bong bóng, tìm kiếm cục bộ & toàn cục, trợ lý AI LLM, quản lý nhóm chat & mã hóa E2EE, báo cáo spam) và viết file `README.md` mô tả hệ thống cùng hướng dẫn chạy.
- **AI trả lời và kết quả thực tế:** Xây dựng hoàn chỉnh 29 lớp giao diện trong `src/user/` (`LoginFrame`, `RegisterDialog`, `ForgotPasswordDialog`, `ProfileDialog`, `ChangePasswordDialog`, `UserMainFrame`, `UserSidebar`, `ChatsTabPanel`, `FriendsTabPanel`, `OnlineTabPanel`, `RequestsTabPanel`, `SearchTabPanel`, `ChatAreaPanel`, `ChatMessageBubble`, `ChatSearchBar`, `GlobalSearchDialog`, `LlmAssistDialog`, `CreateGroupDialog`, `GroupManagementDialog`, `AddGroupMemberDialog`, `SpamReportDialog`,...), lưu 19 hình ảnh giao diện trong `screenshots/` và hoàn thiện `README.md`.

---

### 08/12/2026 - Phân tích đề bài Phiên bản 2, kiến trúc hệ thống và phân chia công việc
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Đọc file "Final Project.pdf", Còn 4 ngày nữa tôi nộp phiên bản 2 của dự án, hệ thống phải chạy được tốt và chính xác với yêu cầu đề. Nhóm tôi đã hoàn thành xong phiên bản 1, giờ chỉ còn phiên bản 2. Hãy phân chia công việc cụ thể, có mô tả chi tiết cho 2 người để hoàn thành xuất sắc đúng dự án này.
- **AI trả lời và kết quả thực tế:** Phân tích đầy đủ 5 trang yêu cầu của `Final Project.pdf` kết hợp khảo sát mã nguồn Phiên bản 1 và schema PostgreSQL sẵn có; chỉ ra các hạng mục còn thiếu cho Phiên bản 2 (bảng CSDL cho phân hệ User và E2EE, bộ chọn năm cho biểu đồ Admin, thư viện JDBC/SMTP/Gson, giao tiếp TCP Socket realtime); đề xuất kiến trúc PostgreSQL JDBC + TCP Socket Server + cấu hình tập trung `config.properties` và phân chia khối lượng 50/50 giữa 2 thành viên.

---

### 09/12/2026 - Điều chỉnh phân công sang mô hình bàn giao nối tiếp 2 pha và tạo `taskDistribute.md`
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Tôi muốn một phân công công việc rõ ràng, trực quan hơn, không cần lập lộ trình theo ngày, tôi muốn chia công việc kiểu Tôi làm xong hết phần công việc của tôi rồi, tôi push lên github để bạn Thọ tải về và làm phần công việc của bạn Thọ và khi bạn Thọ hoàn thành phần công việc của bạn Thọ thì dự án này của nhóm cũng hoàn thành xuất sắc và đúng chính xác với yêu cầu. Viết phân công này vào một file tên là taskDistribute.md
- **AI trả lời và kết quả thực tế:** Thiết kế mô hình bàn giao nối tiếp 2 pha kèm quy tắc phân vùng mã nguồn tránh xung đột (Pha 1 của Tuân: mở rộng CSDL, gói `common`, `server`, toàn bộ 12 chức năng `user`; Pha 2 của Thọ: toàn bộ 9 chức năng `admin`, bổ sung dữ liệu mẫu thống kê, kiểm thử liên thông và hoàn thiện hồ sơ), xuất thành file `taskDistribute.md`.

---

### 09/12/2026 - Tạo bộ luật kỹ thuật `AGENTS.md` và đặc tả sản phẩm `PRD.md`
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Tạo một file luật cho AI trong suốt quá trình thực hiện dự án này tên là AGENTS.md dựa trên file Final Project.pdf, Hãy tạo một file tên là PRD.md mô tả dự án dựa trên file Final Project.pdf.
- **AI trả lời và kết quả thực tế:**
  - Tạo `AGENTS.md` quy định chuẩn lập trình cho toàn dự án: phân vùng mã nguồn 2 pha, cấm hardcode thông số kết nối, bắt buộc dùng `PreparedStatement`, bắt buộc ghi cả `login_history` lẫn `app_open_logs`, xóa tin nhắn theo từng người dùng, băm mật khẩu PBKDF2, mã hóa E2EE thật và xử lý đa luồng Swing bằng `SwingWorker` / `SwingUtilities.invokeLater`.
  - Tạo `PRD.md` đặc tả đầy đủ 9 nhóm chức năng Admin (`A1–A9`), 12 nhóm chức năng User (`U1–U12`), thiết kế 13 bảng CSDL và yêu cầu phi chức năng.

---

### 09/12/2026 - Thiết lập thư viện `lib/`, cấu hình `config.properties` và hợp nhất CSDL `script/chat_app.sql`
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Đọc `AGENTS.md`, `PRD.md` (Mục 2 & Mục 5) và `script/admin_module_schema.sql`. Hãy thực hiện bước thiết lập nền tảng cho Pha 1:
  1. Tạo thư mục `lib/` và chuẩn bị đủ 4 JAR: `postgresql` JDBC driver, `jakarta.mail`, `jakarta.activation`, và `gson`. Đảm bảo `.gitignore` cho phép lưu `lib/` nhưng bỏ qua `bin/`, `out/`, `*.class`.
  2. Tạo `config.properties` và `config.properties.example` ở gốc `Java-final-project` với các khóa: `db.url`, `db.user`, `db.password`, `server.host`, `server.port`, `mail.host`, `mail.port`, `mail.user`, `mail.password`, `llm.api.url`, `llm.api.key`, `llm.model`.
  3. Tạo `script/chat_app.sql` giữ nguyên 100% bảng, index, trigger, view, function của `script/admin_module_schema.sql`, và bổ sung đầy đủ các bảng/cột cho User & E2EE theo Mục 5 của `PRD.md` (`friend_requests`, `blocked_users`, `message_deletions`, `conversation_clears`, `group_keys`, các cột mở rộng của `users`, `chat_groups`, `messages`, `spam_reports`) kèm seed data cơ bản ở cuối file (1 admin + 5–6 user mẫu).
  Tuân thủ tuyệt đối luật phân vùng trong `AGENTS.md` (không sửa `src/admin/`).
- **AI trả lời và kết quả thực tế:** Chuẩn bị đủ 4 thư viện trong `lib/` (`postgresql-42.7.5.jar`, `jakarta.mail-2.0.1.jar`, `jakarta.activation-2.0.1.jar`, `gson-2.11.0.jar`), tạo `config.properties` và `config.properties.example`, hợp nhất `script/chat_app.sql` gồm 13 bảng, 5 View, 5 Function cùng dữ liệu mẫu, chạy kiểm chứng trên PostgreSQL trống thành công không lỗi.

---

### 09/12/2026 - Xây dựng gói lõi dùng chung `src/common/`
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Đọc `AGENTS.md`, `PRD.md` (Mục 2 & Mục 6) và `config.properties`. Hãy xây dựng gói `src/common/` sạch sẽ, có JavaDoc rõ ràng để cả phân hệ User và Admin (Pha 2) tái sử dụng trực tiếp:
  1. `ConfigManager.java`: Đọc `config.properties` (ưu tiên file nằm cùng thư mục `.jar`, fallback về thư mục gốc project).
  2. `DBConnection.java`: Quản lý kết nối JDBC PostgreSQL theo `ConfigManager`, có hàm test kết nối.
  3. `PasswordUtil.java`: Hash & verify mật khẩu bằng `PBKDF2WithHmacSHA256` kèm salt ngẫu nhiên, thêm `generateRandomPassword(int length)`.
  4. `EmailService.java`: Gửi email thật chứa mật khẩu mới qua SMTP (Jakarta Mail, hỗ trợ STARTTLS cho Gmail).
  5. `LlmService.java`: Dùng `java.net.http.HttpClient` + `Gson` gọi LLM API thật theo `config.properties` với 2 hàm: `suggestReplies(List<String> recentMessages)` và `rewriteMessage(String draft, String tone)`.
  6. `CryptoUtil.java`: Dùng `java.security` & `javax.crypto` cho E2EE nhóm (U12g): sinh cặp khóa `RSA-2048`, mã hóa/giải mã Private Key theo mật khẩu user, sinh/bọc/mở khóa nhóm `AES-256-GCM`, mã hóa/giải mã tin nhắn kèm IV Base64.
  7. Tạo `src/common/CommonSelfTest.java` để chạy kiểm thử các lớp trên và đồng bộ hash mật khẩu chuẩn vào seed data của `script/chat_app.sql`.
- **AI trả lời và kết quả thực tế:** Tạo hoàn chỉnh 6 lớp tiện ích lõi trong `src/common/` cùng `CommonSelfTest.java`, đồng bộ chuỗi hash mật khẩu PBKDF2 vào `script/chat_app.sql`; chạy kiểm thử xác nhận kết nối PostgreSQL, băm/xác thực mật khẩu và mã hóa/giải mã E2EE tiếng Việt hoạt động chính xác.

---

### 09/12/2026 - Xây dựng TCP Socket Server thời gian thực (`src/server/`) và `ChatClient`
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Đọc `AGENTS.md` và `PRD.md` (Mục 2, U6a, U8, U11a, U12f). Hãy xây dựng tầng giao tiếp thời gian thực bằng TCP Socket + JSON (Gson):
  1. Trong `src/server/`:
     - `SocketProtocol.java`: Định nghĩa gói tin JSON 1 dòng cho các loại sự kiện: `AUTH`, `PRESENCE_UPDATE`, `ONLINE_LIST`, `CHAT_PRIVATE`, `CHAT_GROUP`, `FRIEND_EVENT`, `GROUP_EVENT`, `FORCE_LOGOUT`.
     - `ClientHandler.java`: Xử lý từng kết nối client trên thread riêng, xác thực theo `userId`, tự dọn dẹp và broadcast `OFFLINE` khi ngắt kết nối.
     - `ChatServer.java`: Quản lý `ConcurrentHashMap<Long, ClientHandler>` các user đang online, chuyển tiếp tin nhắn 1-1 / nhóm (lấy danh sách thành viên nhóm từ `DBConnection`), có hàm `main` riêng, và hàm `ensureLocalServerRunning()` để tự chạy server nhúng nếu `server.host=localhost` và port chưa mở.
  2. Trong `src/user/service/`:
     - `ChatClient.java`: Kết nối TCP tới `ChatServer`, lắng nghe ở luồng nền và trả callback về UI trên `SwingUtilities.invokeLater(...)`, đóng kết nối sạch khi đăng xuất.
- **AI trả lời và kết quả thực tế:** Xây dựng hoàn chỉnh `SocketProtocol`, `ClientHandler`, `ChatServer`, `SocketSelfTest` và `ChatClient`; chạy kiểm thử 2 client kết nối `localhost:5555` xác nhận đồng bộ trạng thái online/offline và chuyển tiếp tin nhắn tức thì.

---

### 09/12/2026 - Hoàn thiện nhóm chức năng Tài khoản & Xác thực (U1–U5)
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Đọc `AGENTS.md`, `PRD.md` (Mục U1–U5) và các file UI: `LoginFrame.java`, `RegisterDialog.java`, `ProfileDialog.java`, `ForgotPasswordDialog.java`, `ChangePasswordDialog.java`, `UserMainFrame.java`. Hãy bỏ mock data và kết nối PostgreSQL + Socket thật cho luồng tài khoản:
  1. Tạo `src/user/service/UserSession.java` (lưu user hiện tại, `PrivateKey` đã giải mã, `ChatClient`) và `src/user/dao/UserAuthDAO.java`.
  2. `RegisterDialog` (U1): Validate đầu vào, kiểm tra trùng username/email, hash MK (`PasswordUtil`), sinh khóa RSA + mã hóa Private Key (`CryptoUtil`), lưu vào `users`.
  3. `LoginFrame` (U5): Kiểm tra MK và trạng thái `locked` (nếu khóa phải chặn + ghi `login_history` thất bại); khi thành công bắt buộc ghi cả `login_history` lẫn `app_open_logs`, giải mã `PrivateKey` vào `UserSession`, gọi `ChatServer.ensureLocalServerRunning()`, kết nối `ChatClient` và mở `UserMainFrame`.
  4. `ProfileDialog` (U2): Tải và cập nhật thông tin thật từ bảng `users`.
  5. `ForgotPasswordDialog` (U3): Sinh MK ngẫu nhiên, cập nhật hash vào DB, gọi `EmailService` gửi email thật bằng `SwingWorker`.
  6. `ChangePasswordDialog` (U4): Xác thực MK cũ, cập nhật hash MK mới và mã hóa lại `encrypted_private_key` theo MK mới.
- **AI trả lời và kết quả thực tế:** Tạo `UserSession`, `UserAuthDAO` và gắn nghiệp vụ thật cho cả 5 màn hình xác thực; chạy thử xác nhận đăng ký tạo khóa RSA, đăng nhập ghi nhận cả `login_history` lẫn `app_open_logs`, chặn tài khoản bị khóa, đổi mật khẩu và gửi email khôi phục mật khẩu hoạt động thật.

---

### 09/12/2026 - Hoàn thiện Bạn bè, Lời mời kết bạn, Online realtime, Tìm kiếm & Báo cáo Spam (U6–U10)
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Đọc `AGENTS.md`, `PRD.md` (Mục U6–U10) và các file UI: `UserSidebar.java`, `FriendsTabPanel.java`, `RequestsTabPanel.java`, `OnlineTabPanel.java`, `SearchTabPanel.java`, `SpamReportDialog.java`, `UserMainFrame.java`. Hãy tạo `src/user/dao/SocialDAO.java`, `src/user/dao/SpamReportDAO.java` và gắn dữ liệu thật + Socket realtime:
  1. `FriendsTabPanel` (U6a–d): Tải từ `v_friend_edges`, lọc theo tên, hiển thị online/offline thực theo `ChatClient`; Hủy kết bạn; Block & hủy kết bạn (xóa `friendships`, xóa `friend_requests` 2 chiều, lưu `blocked_users`).
  2. `RequestsTabPanel` (U7a–b): Tải lời mời chờ (`friend_requests`), lọc theo tên; Đồng ý (insert `friendships` đúng chuẩn `user_id_1 < user_id_2`, bắn `FRIEND_EVENT`) / Từ chối.
  3. `OnlineTabPanel` (U8): Lọc bạn bè đang online realtime theo tên; nút Nhắn tin mở ngay hội thoại 1-1; nút + Nhóm mở `CreateGroupDialog` chọn sẵn người đó.
  4. `SearchTabPanel` (U9): Tìm theo `username` hoặc `full_name` (`f_unaccent`), tuyệt đối ẩn người đã block mình và user đã soft-delete; chặn gửi kết bạn nếu bị block; hỗ trợ Kết bạn, Nhắn tin, + Nhóm.
  5. `SpamReportDialog` (U10): Lưu báo cáo vào `spam_reports` (kèm `category`, `reason`, `evidence`), hỗ trợ block luôn nếu người dùng chọn.
- **AI trả lời và kết quả thực tế:** Tạo `SocialDAO`, `SpamReportDAO` và kết nối dữ liệu DB cùng Socket realtime vào 4 tab xã hội và hộp thoại báo cáo spam; test 2 cửa sổ xác nhận gửi/đồng ý lời mời, chấm online/offline đổi tức thì, block ẩn hoàn toàn khỏi tìm kiếm và báo cáo spam lưu vào PostgreSQL.

---

### 09/12/2026 - Hoàn thiện Chat 1-1 realtime/offline, Lịch sử, Xóa tin per-user & Tìm kiếm tin nhắn (U11a–U11g)
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Đọc `AGENTS.md`, `PRD.md` (Mục U11a–U11g) và các file UI: `ChatDataModels.java`, `ChatsTabPanel.java`, `ChatAreaPanel.java`, `ChatMessageBubble.java`, `ChatInputArea.java`, `ChatSearchBar.java`, `GlobalSearchDialog.java`, `ChatDetailsPanel.java`, `UserMainFrame.java`. Hãy bỏ toàn bộ mock data chat và kết nối PostgreSQL + Socket realtime:
  1. Cập nhật `ChatDataModels.java` với các ID thật (`dbId`, `partnerId`, `groupId`, `senderId`, `isEncrypted`, `keyVersion`) và tạo `src/user/dao/MessageDAO.java`.
  2. `ChatsTabPanel`: Nạp danh sách hội thoại 1-1 và nhóm thật của user hiện tại kèm tin nhắn cuối, tự cập nhật khi có tin mới hoặc khi mở chat từ tab Bạn bè/Online/Tìm kiếm.
  3. Chat 1-1 (U11a–c): Lưu tin vào `messages` rồi gửi `CHAT_PRIVATE` qua `ChatClient` (online thấy tức thì, offline tải lịch sử từ DB khi mở lại).
  4. Xóa tin nhắn per-user (U11d–e): Xóa toàn bộ lịch sử bằng `conversation_clears`; xóa 1 hoặc nhiều tin bằng `message_deletions` (không xóa cứng bảng `messages`).
  5. Tìm kiếm tin nhắn (U11f–g): `ChatSearchBar` (`Ctrl+F`) tìm trong cuộc chat hiện tại, highlight và cuộn tới đúng bong bóng; `GlobalSearchDialog` (`Ctrl+Shift+F`) tìm trên mọi cuộc trò chuyện của user, click kết quả tự mở đúng cuộc chat và cuộn tới đúng đoạn tin nhắn đó.
- **AI trả lời và kết quả thực tế:** Cập nhật `ChatDataModels`, tạo `MessageDAO` và gắn vào toàn bộ khung chat; test 2 cửa sổ xác nhận chat 1-1 realtime khi online, xem lại khi offline, xóa 1/nhiều/toàn bộ tin nhắn chỉ ẩn phía người xóa (bảo toàn DB và phía đối phương), tìm kiếm cục bộ & toàn cục nhảy đúng vị trí tin nhắn.

---

### 09/12/2026 - Tích hợp Trợ lý AI LLM thật vào `LlmAssistDialog` (U11h)
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Đọc `AGENTS.md`, `PRD.md` (Mục U11h), `src/common/LlmService.java`, `src/user/LlmAssistDialog.java`, và `src/user/ChatAreaPanel.java`. Hãy thay thế hoàn toàn gợi ý tĩnh trong `LlmAssistDialog` bằng `LlmService` thật:
  1. Truyền 5–10 tin nhắn gần nhất của cuộc chat hiện tại (đã giải mã nếu là nhóm E2EE) và nội dung nháp trong `ChatInputArea` vào `LlmAssistDialog`.
  2. Tab 1 (Gợi ý phản hồi nhanh): Gọi `LlmService.suggestReplies(...)` trên `SwingWorker` (kèm trạng thái loading và nút "Tạo lại gợi ý"), chọn câu để chèn vào khung nhập chat.
  3. Tab 2 (Viết lại tin nhắn): Gọi `LlmService.rewriteMessage(draft, tone)` trên `SwingWorker` và cho phép áp dụng ngay vào `ChatInputArea`.
  4. Nếu thiếu `llm.api.key` hoặc lỗi mạng/API, hiển thị thông báo lỗi rõ ràng trên UI (không treo EDT, không crash).
- **AI trả lời và kết quả thực tế:** Tích hợp hoàn chỉnh `LlmService` chạy bất đồng bộ vào `LlmAssistDialog` và `ChatAreaPanel`; kiểm thử thực tế cả 2 tab gợi ý theo ngữ cảnh hội thoại và viết lại theo phong cách thành công, chèn thẳng vào ô nhập chat không treo giao diện.

---

### 09/12/2026 - Hoàn thiện Nhóm chat, Phân quyền Admin nhóm & Mã hóa đầu cuối E2EE (U12a–U12g)
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Đọc `AGENTS.md`, `PRD.md` (Mục U12a–U12g), `src/common/CryptoUtil.java` và các file UI: `CreateGroupDialog.java`, `GroupManagementDialog.java`, `AddGroupMemberDialog.java`, `ChatDetailsPanel.java`, `ChatAreaPanel.java`, `GlobalSearchDialog.java`. Hãy tạo `src/user/dao/GroupDAO.java`, `src/user/service/GroupEncryptionService.java` và hoàn thiện Nhóm chat + E2EE thật:
  1. Chức năng nhóm (U12a–f): `CreateGroupDialog` bắt buộc chọn tối thiểu 1 thành viên khác, người tạo là `admin`, thành viên mới là `member`, bắn `GROUP_EVENT`; `GroupManagementDialog` & `AddGroupMemberDialog` hỗ trợ đổi tên nhóm (update DB + broadcast), thêm thành viên, gán quyền admin nhóm, xóa thành viên (chỉ admin nhóm được xóa, kiểm tra cả UI và `GroupDAO`); chat nhóm realtime (`CHAT_GROUP`) & offline lưu `messages.group_id`.
  2. Mã hóa nhóm E2EE (U12g): Khi tạo hoặc bật E2EE thì sinh Group Key `AES-256-GCM`, bọc bằng RSA `public_key` từng thành viên lưu vào `group_keys (key_version = 1)`, đặt `chat_groups.is_encrypted = true`; thêm thành viên vào nhóm mã hóa sẽ bọc khóa cho thành viên mới; tin nhắn nhóm mã hóa lưu ciphertext Base64 + `iv` + `key_version` trong DB và tự giải mã khi hiển thị/tìm kiếm; khi Admin xóa thành viên khỏi nhóm mã hóa thì tự động xoay khóa `key_version + 1` chỉ phân phối cho các thành viên còn lại.
- **AI trả lời và kết quả thực tế:** Tạo `GroupDAO` và `GroupEncryptionService`, kết nối toàn bộ dialog quản lý nhóm và khung chat nhóm; test 3 cửa sổ xác nhận tạo nhóm, phân quyền Admin/Member, chat nhóm realtime, bật E2EE lưu bản mã Base64 trong PostgreSQL và xoay khóa `key_version` khi xóa thành viên hoạt động chính xác.

---

### 09/12/2026 - Viết báo cáo chi tiết dự án `report.md`
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Viết cho tôi báo cáo chi tiết rõ ràng của dự án này theo mẫu, chia theo từng mục rõ ràng, dễ thấy. Viết vào file report.md
- **AI trả lời và kết quả thực tế:** Đọc trực tiếp toàn bộ mã nguồn thực tế, thư viện `lib/` và schema `script/chat_app.sql`; tạo file `report.md` đầy đủ 9 mục chuẩn theo `Final Project.pdf` gồm thông tin nhóm, công việc từng thành viên, bảng đóng góp, kỹ thuật nổi bật, sơ đồ kiến trúc & luồng xử lý, thiết kế 13 bảng CSDL và hướng dẫn sử dụng kèm 19 hình ảnh phân hệ User.

---

### 18/12/2026 - Kiểm tra mức độ hoàn thành tổng thể dự án sau khi ghép Pha 2
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Kiểm tra dự án Java của nhóm tôi hoàn thành chưa
- **AI trả lời và kết quả thực tế:** Rà soát toàn bộ mã nguồn 2 phân hệ sau khi ghép phần Admin của Thọ; xác nhận đủ 12/12 chức năng User và 9/9 chức năng Admin + Dashboard + Đăng nhập Admin kết nối PostgreSQL thật, đồng thời chỉ rõ các hạng mục hồ sơ còn thiếu cần hoàn thiện trước khi nộp (mục 7.3 và mục 8 trong `Report.docx`, Báo cáo tự đánh giá và đóng gói cuối).

---

## Phần 2: Nhật ký sử dụng AI — Thôi Đặng Trường Thọ (MSSV: 23127487)

> *(Phần dưới đây để Thôi Đặng Trường Thọ điền tiếp theo cùng định dạng)*

### dd/mm/2026 - [Tên công việc]
- **Công cụ:** [Tên công cụ AI sử dụng]
- **Prompt:** [Nội dung câu prompt đã sử dụng]
- **AI trả lời và kết quả thực tế:** [Tóm tắt câu trả lời của AI và kết quả thực tế đã đạt được]
