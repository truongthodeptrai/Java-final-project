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

### 18/12/2026 - Kiểm tra mức độ hoàn thành tổng thể dự án sau khi ghép Pha 2
- **Công cụ:** Antigravity - Gemini Neon
- **Prompt:** Kiểm tra dự án Java của nhóm tôi hoàn thành chưa
- **AI trả lời và kết quả thực tế:** Rà soát toàn bộ mã nguồn 2 phân hệ sau khi ghép phần Admin của Thọ; xác nhận đủ 12/12 chức năng User và 9/9 chức năng Admin + Dashboard + Đăng nhập Admin kết nối PostgreSQL thật, đồng thời chỉ rõ các hạng mục hồ sơ còn thiếu cần hoàn thiện trước khi nộp (mục 7.3 và mục 8 trong `Report.docx`, Báo cáo tự đánh giá và đóng gói cuối).

---

## Phần 2: Nhật ký sử dụng AI — Thôi Đặng Trường Thọ (MSSV: 23127487)

- **Công cụ sử dụng:** ChatGPT (OpenAI), GPT-6.2, nền tảng web chatgpt.com.
- **Thời gian:** Trong giai đoạn hoàn thiện phân hệ Admin và tích hợp dự án, tháng 12/2026. Các ngày bên dưới được đối chiếu với lịch sử trao đổi và commit Git; giờ ghi trong mục commit là giờ Việt Nam (UTC+7), không phải giờ truy cập AI. Giờ gửi từng prompt cần đối chiếu thêm trong lịch sử chat vì không lưu đầy đủ.
- **Minh chứng:** Lịch sử trò chuyện với ChatGPT, ảnh chụp giao diện Admin/User, kết quả truy vấn PostgreSQL và lịch sử commit. Các prompt bên dưới được diễn đạt lại theo dạng yêu cầu công việc, tóm tắt nội dung đã trao đổi và không phải trích dẫn nguyên văn.

### 16–18/12/2026 - Hoàn thiện các chức năng của phân hệ Admin
- **Công cụ:** ChatGPT - GPT-6.2.
- **Prompt:** Hoàn thiện các chức năng của phân hệ Admin theo đề bài, kết nối với PostgreSQL và xây dựng biểu đồ thống kê người đăng ký, người hoạt động theo tháng và năm. Bổ sung Dashboard và chức năng đăng nhập dành cho quản trị viên.
- **AI trả lời và kết quả thực tế:** AI hỗ trợ triển khai và chỉnh sửa các panel Java Swing, câu truy vấn và cách gọi các hàm thống kê SQL như `fn_new_users_by_month`, `fn_active_users_by_month` và `fn_dashboard_stats`. Các chức năng được tổ chức theo từng trang quản trị và lấy dữ liệu từ DB thay vì dùng dữ liệu cố định.
- **Phần tự thực hiện/kiểm tra:** Tôi tích hợp mã vào project, chạy từng giao diện và đối chiếu với các yêu cầu của đề bài. Các chức năng được commit theo từng trang; mốc commit hoàn thiện biểu đồ hoạt động, Dashboard và đăng nhập Admin là 18/12/2026 lúc 10:28.

---

### 18/12/2026 - Điều chỉnh bố cục, chức năng quản lý người dùng và các tab Admin
- **Công cụ:** ChatGPT - GPT-6.2.
- **Prompt:** Điều chỉnh giao diện quản lý người dùng: thay icon tài khoản Admin, sắp xếp danh sách theo ID tăng dần và điều chỉnh độ rộng các cột. Sắp xếp lại các tab quản trị theo danh sách yêu cầu trong đề bài, loại bỏ hoặc chuyển những thao tác nằm không đúng vị trí.
- **AI trả lời và kết quả thực tế:** AI đề xuất bố cục thanh điều hướng, chỉnh icon tài khoản Admin, bố trí lại các nút thao tác và điều chỉnh `UserPanel.java`, `MainFrame.java`, `Sidebar.java` cùng các panel liên quan. Các chức năng được sắp xếp lại theo nhóm yêu cầu trong đề bài để dễ tìm và dễ thao tác. AI hỗ trợ viết mã phần giao diện và sắp xếp/lọc dữ liệu.
- **Phần tự thực hiện/kiểm tra:** Tôi chạy ChatAdmin, chụp ảnh các trang đang sử dụng, kiểm tra những tính năng nằm sai vị trí và yêu cầu chỉnh lại theo mong muốn. Sau khi kiểm tra, tôi commit các thay đổi giao diện theo từng chức năng (18/12/2026, khoảng 21:04–21:06).

---

### 18/12/2026 - Cập nhật mật khẩu, khởi tạo lại mật khẩu và tìm hiểu E2EE
- **Công cụ:** ChatGPT - GPT-6.2.
- **Prompt:** Bổ sung chức năng cập nhật mật khẩu và khởi tạo lại mật khẩu trong trang quản lý người dùng. Khi khởi tạo lại, tạo mật khẩu ngẫu nhiên và gửi về email của người dùng. Giải thích khái niệm E2EE và ảnh hưởng của việc đổi hoặc đặt lại mật khẩu đối với các khóa mã hóa.
- **AI trả lời và kết quả thực tế:** AI hỗ trợ thêm hai thao tác mật khẩu trong `UserPanel.java`, xử lý nghiệp vụ trong `UserDAO.java` và sử dụng các lớp tiện ích mật khẩu/email có sẵn. Khi gặp lỗi biên dịch không tìm thấy hàm `resetPasswordAndSendEmail(Long, String)`, tôi gửi lỗi cho AI để hỗ trợ tìm nguyên nhân và bổ sung phương thức tương ứng. AI cũng giải thích mã hóa đầu cuối, việc khóa riêng liên quan đến mật khẩu và sự khác nhau giữa đổi mật khẩu khi còn biết mật khẩu cũ với việc đặt lại mật khẩu.
- **Phần tự thực hiện/kiểm tra:** Tôi kiểm tra lỗi biên dịch và các nút chức năng trên giao diện, tìm hiểu lại E2EE trước khi sử dụng. Phần giải thích này hỗ trợ hiểu mã nguồn; không xem đó là bằng chứng đã kiểm thử đầy đủ SMTP hoặc mọi trường hợp khôi phục khóa E2EE.

---

### 19/12/2026 - Đồng bộ giao diện bảng và thứ tự sắp xếp ở Admin
- **Công cụ:** ChatGPT - GPT-6.2.
- **Prompt:** Đồng bộ giao diện bảng ở các trang Admin. Thu gọn cột ID, căn trái dữ liệu trong cột, phân bổ độ rộng phù hợp với nội dung ở từng bảng. Đặt thứ tự sắp xếp mặc định theo ID tăng dần cho danh sách nhóm trò chuyện và báo cáo spam.
- **AI trả lời và kết quả thực tế:** AI hỗ trợ tạo phần định dạng bảng dùng chung `AdminTableStyle.java`, thu gọn cột ID, căn trái dữ liệu, phân bổ độ rộng cho cột tên và email; chỉnh mặc định ID tăng dần ở nhóm trò chuyện và báo cáo spam. Các thay đổi giúp bảng ở những trang Admin nhất quán hơn.
- **Phần tự thực hiện/kiểm tra:** Tôi mở các tab và hộp thoại danh sách bạn bè, so sánh giao diện trước và sau, kiểm tra thứ tự ID. Những phần chưa hợp lý được phản hồi bằng ảnh chụp màn hình. Mốc commit: 19/12/2026 lúc 10:15, 10:26 và 10:27.

---

### 19/12/2026 - Bổ sung dữ liệu mẫu và kiểm tra thống kê PostgreSQL
- **Công cụ:** ChatGPT - GPT-6.2.
- **Prompt:** Bổ sung dữ liệu mẫu phục vụ kiểm thử thống kê với 14 người dùng đăng ký trong năm 2025 và 2026, quan hệ bạn bè, nhóm chat, lịch sử đăng nhập, hoạt động, tin nhắn và báo cáo spam. Cung cấp truy vấn PostgreSQL để đối chiếu kết quả thống kê trên giao diện Admin.
- **AI trả lời và kết quả thực tế:** AI hỗ trợ bổ sung dữ liệu mẫu gồm 14 user đăng ký trong năm 2025–2026, 3 nhóm chat, các quan hệ bạn bè nhiều tầng, lịch sử đăng nhập, hoạt động, tin nhắn và báo cáo spam. AI viết các câu lệnh SQL để kiểm tra số lượng đăng ký và hoạt động theo tháng, giúp đối chiếu số liệu ở Admin.
- **Phần tự thực hiện/kiểm tra:** Tôi import dữ liệu vào PostgreSQL trên máy, chạy trực tiếp truy vấn kết hợp `fn_new_users_by_month` và `fn_active_users_by_month` cho hai năm. Kết quả trả về 24 dòng, tôi đối chiếu với biểu đồ và xác nhận số liệu khớp. Mốc commit dữ liệu mẫu là 19/12/2026 lúc 10:28.

---

### 19/12/2026 - Kiểm thử liên thông Admin và User
- **Công cụ:** ChatGPT - GPT-6.2.
- **Prompt:** Hướng dẫn kiểm thử liên thông giữa Admin và User theo từng bước, bao gồm đăng ký, đăng nhập, kết bạn, nhắn tin cá nhân và nhóm, báo cáo spam, khóa và mở khóa tài khoản. Cung cấp các câu lệnh SQL để kiểm tra dữ liệu phát sinh và đối chiếu với giao diện Admin.
- **AI trả lời và kết quả thực tế:** AI đề xuất các bước kiểm tra đăng ký tài khoản, kết bạn, nhắn tin cá nhân, tạo nhóm, báo cáo spam và thao tác khóa tài khoản trên Admin. AI cũng cung cấp các câu lệnh SQL để đối chiếu dữ liệu phát sinh trong quá trình kiểm thử.
- **Phần tự thực hiện/kiểm tra:** Tôi trực tiếp mở các cửa sổ Admin và User, đăng ký tài khoản thử, kết bạn và nhắn tin qua lại. Tôi tạo nhóm `INTEGRATION-GROUP`, gửi báo cáo spam, bấm Làm mới trên Admin để xem các thay đổi. Sau khi khóa tài khoản `ccdemo_01`, tôi thử đăng nhập lại và thấy thông báo tài khoản bị khóa. Kết quả PostgreSQL có bản ghi `is_success = false` và `failure_reason = 'account_locked'` lúc 15:19 ngày 19/12/2026. Các ảnh giao diện và kết quả truy vấn đã được gửi trong cuộc trò chuyện. Nhóm tích hợp được tạo ở chế độ không mã hóa trong lần thử này, nên kết quả không đại diện cho kiểm thử E2EE.

---

### 19/12/2026 - Sửa bố cục giao diện User và xử lý cảnh báo Java
- **Công cụ:** ChatGPT - GPT-6.2.
- **Prompt:** Chỉnh lại khoảng cách giữa các bong bóng tin nhắn và bố cục danh sách thành viên nhóm. Đặt checkbox, avatar và thông tin tài khoản trên cùng một dòng. Sau khi xem lại giao diện, giữ cách hiển thị tin nhắn từ trên xuống. Giải thích lỗi không tìm thấy lớp AdminTableStyle và cảnh báo trường userId chưa được sử dụng.
- **AI trả lời và kết quả thực tế:** AI hỗ trợ chỉnh bố cục tại `ChatAreaPanel.java`, `ChatMessageBubble.java`, `CreateGroupDialog.java` và các lớp giao diện liên quan. Sau khi trao đổi, tôi chọn giữ tin nhắn xuất hiện từ trên xuống và giảm khoảng cách giữa các bong bóng tin nhắn; checkbox chọn thành viên được đặt chung dòng với thông tin tài khoản. AI cũng giải thích lỗi không tìm thấy `AdminTableStyle` và cảnh báo trường `ActivityUser.userId` chưa được sử dụng.
- **Phần tự thực hiện/kiểm tra:** Tôi lựa chọn cách hiển thị cuối cùng, chạy các lệnh kiểm tra và xem lại giao diện trên máy. Nội dung trợ giúp ở đây chủ yếu là sửa bố cục và giải thích lỗi, còn quyết định giữ kiểu hiển thị từ trên xuống là của tôi.

---

### 19/12/2026 - Đóng gói bản release và kiểm thử trên database mới
- **Công cụ:** ChatGPT - GPT-6.2.
- **Prompt:** Đóng gói lại thư mục release gồm ba file JAR chạy độc lập, nhúng thư viện cần thiết và chuẩn bị file cấu hình kết nối. Hướng dẫn kiểm thử bản release tại đường dẫn khác, sử dụng database PostgreSQL mới để kiểm tra ứng dụng chạy được mà không cần IDE hoặc mã nguồn.
- **AI trả lời và kết quả thực tế:** AI hỗ trợ đóng gói ba file JAR chạy độc lập (`admin.jar`, `user.jar`, `server.jar`) có các thư viện cần thiết, chuẩn bị SQL và cấu hình mẫu trong `release/`. AI hướng dẫn sao chép thư mục này sang đường dẫn khác, tạo DB mới, đổi thông tin kết nối và chạy bằng `java -jar` mà không cần mở IDE.
- **Phần tự thực hiện/kiểm tra:** Tôi chạy thử release trên máy Linux với một database mới, kiểm tra khả năng khởi chạy các phân hệ và xác nhận đã hoàn thành việc kiểm thử ở môi trường riêng. Tôi cũng kiểm tra phần cấu hình để người khác có thể nhập thông tin PostgreSQL của họ.

---
