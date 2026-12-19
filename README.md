# ĐỒ ÁN CUỐI KỲ: HỆ THỐNG CHAT (CHATCONNECT)
> **Môn học:** Lập trình ứng dụng Java  
> **Khoa:** Công nghệ Thông tin - BM. Công nghệ Phần mềm  
> **Trường:** Đại học Khoa học Tự nhiên, ĐHQG-HCM  
> **Giai đoạn:** Phiên bản hoàn thiện – tích hợp Admin, User, Server và PostgreSQL

---

## 1. Giới thiệu Đồ án
Dự án **ChatConnect** là hệ thống ứng dụng trò chuyện trực tuyến (Chat Desktop Application) được xây dựng bằng ngôn ngữ **Java** và thư viện đồ họa **Java Swing / AWT** theo phong cách giao diện hiện đại (Modern Flat & Rounded UI), tối ưu trải nghiệm người dùng và đáp ứng chuẩn kiến trúc phần mềm.

Hệ thống gồm hai phân hệ giao diện và một máy chủ xử lý kết nối thời gian thực:
1. **ChatAdmin:** quản lý người dùng, nhóm chat, báo cáo và thống kê.
2. **ChatConnect User:** đăng nhập, kết bạn, nhắn tin cá nhân và nhóm.
3. **Socket Server:** xử lý kết nối TCP và trao đổi sự kiện giữa các User.

Cả Admin, User và Server dùng chung cơ sở dữ liệu PostgreSQL. Ứng dụng có thể chạy độc lập từ thư mục `release/` bằng lệnh `java -jar`, không cần IDE. Xem [mục 5 – Hướng dẫn chạy bản release](#5-hướng-dẫn-chạy-bản-release).

---

## 2. Danh sách Chức năng chi tiết (Theo Đề bài)

### A. Phân hệ dành cho Người quản trị (Admin)

- **Dashboard:** tổng số người dùng, hoạt động hôm nay, nhóm trò chuyện, báo cáo spam chờ xử lý và lượt đăng nhập thành công gần đây. Chỉ tài khoản có quyền Admin và đang hoạt động mới được đăng nhập.

1. **Quản lý danh sách người dùng:**
   - Xem thông tin đầy đủ: Tên đăng nhập, họ tên, địa chỉ, ngày sinh, giới tính, email.
   - Lọc danh sách theo tên / tên đăng nhập / trạng thái tài khoản.
   - Sắp xếp mặc định theo ID tăng dần; có thể sắp xếp theo họ tên hoặc ngày tạo tài khoản.
   - Thao tác: Thêm người dùng mới, cập nhật thông tin, xóa người dùng.
   - Khóa / mở khóa tài khoản người dùng.
   - Cập nhật / reset mật khẩu cho người dùng.
   - Xem lịch sử đăng nhập chi tiết của từng tài khoản.
   - Xem danh sách bạn bè của người dùng.
2. **Xem danh sách đăng nhập theo thời gian:**
   - Hiển thị danh sách lịch sử đăng nhập theo trình tự thời gian (thời gian, username, họ tên).
3. **Quản lý danh sách nhóm chat:**
   - Sắp xếp mặc định theo ID tăng dần; hỗ trợ sắp xếp theo tên hoặc ngày tạo và lọc theo tên nhóm.
   - Xem danh sách thành viên chi tiết của từng nhóm chat.
   - Xem danh sách quản trị viên (Admin) của nhóm chat.
4. **Quản lý danh sách báo cáo spam / vi phạm:**
   - Sắp xếp mặc định theo ID tăng dần; hỗ trợ sắp xếp theo thời gian hoặc tên đăng nhập bị báo cáo.
   - Lọc báo cáo theo khoảng thời gian, tên đăng nhập hoặc email.
   - Thực hiện khóa tài khoản người dùng vi phạm trực tiếp từ báo cáo.
5. **Danh sách người dùng đăng ký mới:**
   - Chọn khoảng thời gian (Từ ngày - Đến ngày) để hiển thị danh sách người dùng đăng ký mới.
   - Sắp xếp theo tên / ngày tạo / email; lọc theo tên hoặc email.
6. **Biểu đồ thống kê người dùng đăng ký mới:**
   - Chọn năm thống kê, vẽ biểu đồ dạng cột (Bar Chart) với trục hoành là tháng (1 - 12) và trục tung là số lượng người đăng ký mới.
7. **Thống kê người dùng và số lượng bạn bè:**
   - Bảng thống kê hiển thị: 1 cột số lượng bạn bè trực tiếp, 1 cột tính luôn bạn của bạn bè.
   - Lọc danh sách theo số lượng bạn trực tiếp (bằng, nhỏ hơn, lớn hơn 1 số cụ thể).
8. **Thống kê người dùng hoạt động:**
   - Chọn khoảng thời gian, xem số liệu hoạt động: số lần mở app, chat với bao nhiêu người, tham gia bao nhiêu nhóm.
   - Lọc theo số lượng hoạt động (bằng, nhỏ hơn, lớn hơn 1 số nhập vào).
9. **Biểu đồ người dùng hoạt động theo năm:**
   - Chọn năm, vẽ biểu đồ cột thể hiện số lượng người có mở ứng dụng qua từng tháng.

---

### B. Phân hệ dành cho Người sử dụng (User)
1. **Đăng ký tài khoản (`RegisterDialog`):**
   - Đầy đủ thông tin: Tên đăng nhập, Mật khẩu, Xác nhận mật khẩu, Họ và tên, Email, Ngày sinh (ComboBox Ngày/Tháng/Năm), Giới tính (Nam/Nữ/Khác), Địa chỉ.
2. **Cập nhật thông tin tài khoản (`ProfileDialog`):**
   - Xem Username cố định; cập nhật Họ tên, Email, Ngày sinh, Địa chỉ, Giới tính, Avatar.
3. **Khởi tạo lại mật khẩu (`ForgotPasswordDialog`):**
   - Nhập Username hoặc Email; hệ thống phát sinh mật khẩu ngẫu nhiên và gửi tới email.
4. **Cập nhật mật khẩu (`ChangePasswordDialog`):**
   - Nhập Mật khẩu hiện tại, Mật khẩu mới, Xác nhận mật khẩu; hướng dẫn tiêu chuẩn mật khẩu an toàn.
5. **Đăng nhập (`LoginFrame`):**
   - Bố cục 2 cột chuyên nghiệp: Hero Brand Banner + Form đăng nhập (Username, Password, Remember Me, Show/Hide Password), liên kết Đăng ký & Quên mật khẩu.
6. **Danh sách bạn bè (`FriendsTabPanel`):**
   - Hiển thị danh bạ bạn bè, lọc theo tên, chấm tròn online xanh lá / offline xám kèm thời gian hoạt động.
   - Nút "+ Thêm bạn" chuyển nhanh sang tìm kiếm để kết bạn.
   - Nút "Hủy bạn" và nút "Chặn" (Block - hủy kết bạn và chặn vĩnh viễn không cho gửi lại lời mời).
7. **Danh sách yêu cầu kết bạn (`RequestsTabPanel`):**
   - Hiển thị lời mời kết bạn kèm ô nhập lọc theo tên (`txtFilterRequests`).
   - Hai nút thao tác nhanh: "Đồng ý" (xanh lá) và "Từ chối" (xám).
8. **Danh sách bạn bè đang online (`OnlineTabPanel`):**
   - Lọc theo tên, hiển thị avatar có chấm trực tuyến, nút "Nhắn tin" ngay và nút "+ Nhóm" tạo group nhanh.
9. **Tìm người dùng (`SearchTabPanel`):**
   - Tìm theo Username hoặc họ tên; không hiển thị người đã block.
   - Kết quả tìm kiếm cung cấp đủ nút: "Nhắn tin" (chat trực tiếp), "+ Nhóm" (tạo nhóm cùng người đó), và "Kết bạn" / "Đã gửi mời".
10. **Báo cáo vi phạm / Spam (`SpamReportDialog`):**
    - Kích hoạt khi có người nhắn tin làm phiền.
    - Chọn 5 phân loại lý do (Spam, Lừa đảo, Quấy rối, Đồi trụy, Khác), nhập mô tả chi tiết, tùy chọn đính kèm bằng chứng tin nhắn và tùy chọn chặn người dùng.
11. **Khung trò chuyện (`ChatAreaPanel`, `ChatMessageBubble`, `ChatSearchBar`, `GlobalSearchDialog`, `LlmAssistDialog`):**
    - Xem lịch sử tin nhắn dạng bong bóng, tin gửi căn phải và tin nhận căn trái. Tin nhắn xếp từ trên xuống, khoảng cách giữa các tin được thu gọn; hỗ trợ nhắn tin thời gian thực qua TCP Socket.
    - Xóa toàn bộ lịch sử trò chuyện (nút "Xóa chat" kèm xác nhận).
    - Xóa một hoặc vài dòng tin nhắn (chuột phải > "Xóa tin nhắn này" hoặc "Chọn & Xóa nhiều tin nhắn" với danh sách CheckBox).
    - Tìm kiếm chuỗi trong chat 1 người (`ChatSearchBar`, `Ctrl+F`), phím Lên/Xuống duyệt qua các kết quả khớp, tự động highlight viền cam và cuộn tới vị trí tin nhắn.
    - Tìm kiếm tin nhắn toàn cục trên tất cả cuộc trò chuyện (`GlobalSearchDialog`, `Ctrl+Shift+F`), hiển thị ngữ cảnh tin nhắn, nhấp vào để chuyển thẳng đến đoạn chat.
    - Tích hợp Trợ lý AI (`LlmAssistDialog`): Gợi ý phản hồi nhanh theo tình huống và Viết lại/Tinh chỉnh phong cách tin nhắn (Lịch sự, Thân thiện, Ngắn gọn,...).
12. **Nhóm chat (`CreateGroupDialog`, `GroupManagementDialog`, `AddGroupMemberDialog`):**
    - Tạo nhóm chat: đặt tên nhóm, chọn ít nhất một thành viên khác; checkbox, avatar và tên tài khoản được căn trên cùng một hàng.
    - Đổi tên nhóm chat có lưu và phát thông báo hệ thống.
    - Thêm thành viên mới vào nhóm chat.
    - Gán quyền Admin / Hạ quyền thành viên.
    - Xóa thành viên khỏi nhóm: Chỉ Admin nhóm mới có quyền xóa (nút xóa bị vô hiệu hóa kèm tooltip đối với Member thường).
    - Trò chuyện nhóm có hiển thị tên người gửi trong bong bóng chat.
    - Hỗ trợ **mã hóa đầu cuối nhóm chat (E2EE)** với AES-GCM và RSA, hiển thị trạng thái mã hóa trong hội thoại.

---

## 3. Công nghệ và cấu trúc dự án

| Thành phần | Công nghệ |
| --- | --- |
| Giao diện | Java Swing / AWT |
| Cơ sở dữ liệu | PostgreSQL, JDBC |
| Kết nối thời gian thực | TCP Socket, Gson (JSON) |
| Bảo mật mật khẩu | PBKDF2 với HMAC-SHA256 |
| Mã hóa nhóm | RSA, AES-GCM |
| Gửi email | Jakarta Mail, SMTP |
| Trợ lý AI | LLM API qua HTTP |
| Đóng gói | Executable Fat JAR |

```text
Java-final-project/
├── README.md
├── AI-LOG.md
├── .gitignore
├── config.properties.example         # Cấu hình mẫu (không chứa thông tin cá nhân)
├── config.properties                 # Cấu hình cục bộ (tạo khi chạy từ source)
├── lib/                              # Các thư viện JAR
├── script/
│   ├── chat_app.sql                  # Schema, hàm thống kê và dữ liệu mẫu
│   ├── admin.sql                     # Các câu lệnh SQL quản trị
│   └── database_migration.sql         # Cập nhật schema database
├── src/
│   ├── admin/
│   │   ├── Main.java                 # Điểm khởi chạy ChatAdmin
│   │   └── dao/
│   ├── user/
│   │   ├── LoginFrame.java           # Điểm khởi chạy ChatConnect
│   │   ├── dao/
│   │   └── service/
│   ├── server/
│   │   └── ChatServer.java           # Điểm khởi chạy Socket Server
│   └── common/                       # Cấu hình, JDBC, email, mã hóa, LLM...
├── out/                              # Bytecode sau khi biên dịch (được tạo khi build source)
└── release/                          # Bản chạy độc lập
    ├── admin.jar
    ├── user.jar
    ├── server.jar
    ├── config.properties
    └── chat_app.sql
```

## 4. Yêu cầu môi trường

- Java 17 trở lên (khuyến nghị Java 21). Cần **JDK đầy đủ** nếu muốn biên dịch hoặc build lại.
- PostgreSQL 13 trở lên, hỗ trợ ICU và hai extension `unaccent`, `pg_trgm`.
- Có môi trường desktop để mở cửa sổ Java Swing.
- Lệnh `psql` có trong PATH (hoặc mở terminal của PostgreSQL / chỉ định đường dẫn cài đặt).
- Internet và thông tin SMTP/LLM hợp lệ nếu sử dụng tính năng gửi email hoặc trợ lý AI.

Kiểm tra trên Linux hoặc Windows:

```bash
java -version
psql --version
```

Nếu biên dịch từ mã nguồn, kiểm tra thêm `javac -version`.

## 5. Hướng dẫn chạy bản release

### 5.1. Bước 1 — Tải project

Mở Terminal (Linux/macOS) hoặc PowerShell (Windows):

```bash
git clone https://github.com/truongthodeptrai/Java-final-project.git
cd Java-final-project/release
```

Kiểm tra thư mục hiện tại có đủ `server.jar`, `admin.jar`, `user.jar` và `chat_app.sql`. Không cần IDE để chạy các file JAR.

### 5.2. Bước 2 — Tạo database

Khởi động PostgreSQL. Chạy lệnh sau trên Linux, macOS hoặc Windows:

```bash
psql -h localhost -U postgres -d postgres -c "CREATE DATABASE chatconnect;"
```

Nhập mật khẩu PostgreSQL khi được yêu cầu. Nếu database `chatconnect` đã tồn tại, sử dụng một tên khác và thay tên tương ứng ở các bước sau. Nếu đã có database ChatConnect tương thích, có thể bỏ qua bước tạo và import.

### 5.3. Bước 3 — Import dữ liệu

Chạy một trong hai nhóm lệnh sau tại thư mục `release/`.

**Linux/macOS:**

```bash
PGCLIENTENCODING=UTF8 psql -h localhost -U postgres -d chatconnect -v ON_ERROR_STOP=1 -f chat_app.sql
```

**Windows PowerShell:**

```powershell
$env:PGCLIENTENCODING = "UTF8"
psql -h localhost -U postgres -d chatconnect -v ON_ERROR_STOP=1 -f .\chat_app.sql
```

Kiểm tra dữ liệu mẫu (lệnh dùng được trên cả hai hệ điều hành):

```bash
psql -h localhost -U postgres -d chatconnect -c "SELECT COUNT(*) FROM users WHERE username LIKE 'ccdemo_%';"
```

Khi import thành công vào database mới, kết quả là 14 tài khoản demo. File `chat_app.sql` đã chứa schema và dữ liệu mẫu; không import lại vào database đang sử dụng.

### 5.4. Bước 4 — Cấu hình kết nối

Nếu chưa có `config.properties`, sao chép file cấu hình mẫu tại thư mục gốc project.

**Linux/macOS:**

```bash
cp ../config.properties.example config.properties
```

**Windows PowerShell:**

```powershell
Copy-Item ..\config.properties.example .\config.properties
```

Mở `release/config.properties` bằng trình soạn thảo văn bản và chỉnh các dòng sau:

```properties
db.url=jdbc:postgresql://localhost:5432/chatconnect
db.user=postgres
db.password=YOUR_DB_PASSWORD

server.host=localhost
server.port=5555
```

Thay `YOUR_DB_PASSWORD` bằng mật khẩu PostgreSQL trên máy. Nếu dùng database, tài khoản hoặc cổng khác, sửa các giá trị tương ứng rồi lưu file.

Các cấu hình bổ sung:

- Gửi email đặt lại mật khẩu: `mail.host`, `mail.port`, `mail.user`, `mail.password`.
- Trợ lý AI: `llm.api.url`, `llm.api.key`, `llm.model`.

Không đưa mật khẩu hoặc API key cá nhân vào Git.

### 5.5. Bước 5 — Khởi chạy Socket Server

Tại thư mục `release/`, chạy:

```bash
java -jar server.jar
```

Server phải kết nối được PostgreSQL và lắng nghe trên cổng đã cấu hình (mặc định 5555). Giữ cửa sổ terminal này mở.

### 5.6. Bước 6 — Mở phân hệ quản trị (ChatAdmin)

Mở terminal thứ hai tại cùng thư mục `release/`:

```bash
java -jar admin.jar
```

Đăng nhập bằng tài khoản quản trị có sẵn trong database mới:

- Tên đăng nhập: `admin`
- Mật khẩu: `admin123`

Nếu sử dụng database kiểm thử đã tạo thủ công tài khoản quản trị `admin_test` với mật khẩu `admintest` thì có thể đăng nhập bằng tài khoản đó. Tài khoản này không có sẵn trong `chat_app.sql`.

### 5.7. Bước 7 — Mở phân hệ người dùng (ChatConnect User)

Mở terminal thứ ba tại thư mục `release/`:

```bash
java -jar user.jar
```

Đăng nhập bằng tài khoản:

- Tên đăng nhập: `an_nguyen`
- Mật khẩu: `user123`

Để demo nhắn tin giữa hai người dùng, mở thêm một terminal tại thư mục `release/`:

```bash
java -jar user.jar
```

Đăng nhập cửa sổ thứ hai bằng `binh_tran` / `user123`.

### 5.8. Tài khoản demo

Các tài khoản có sẵn khi import `chat_app.sql` vào database mới:

| Phân hệ | Tên đăng nhập | Mật khẩu |
| --- | --- | --- |
| Admin | `admin` | `admin123` |
| User 1 | `an_nguyen` | `user123` |
| User 2 | `binh_tran` | `user123` |
| User 3 | `chau_le` | `user123` |
| User 4 | `dung_pham` | `user123` |

Ngoài ra, có 14 tài khoản mẫu từ `ccdemo_01` đến `ccdemo_14`, mật khẩu ban đầu là `DemoSeed2026!`. Tài khoản `ccdemo_13` được khóa sẵn.

## 6. Xử lý lỗi thường gặp

| Lỗi | Cách xử lý |
| --- | --- |
| Không tìm thấy `java` hoặc `psql` | Kiểm tra cài đặt Java/PostgreSQL và PATH. |
| `UnsupportedClassVersionError` | Sử dụng Java 17 trở lên. |
| `Unable to access jarfile` | Kiểm tra đang mở terminal tại thư mục `release/`. |
| Không kết nối được PostgreSQL | Kiểm tra PostgreSQL, tên database, tài khoản và mật khẩu trong config. |
| Không kết nối được Socket Server | Kiểm tra Server đang chạy và địa chỉ, cổng trong config. |
| Không đăng nhập được Admin | Kiểm tra tài khoản có quyền quản trị và chưa bị khóa. |
| Không gửi được email hoặc gọi AI | Kiểm tra cấu hình SMTP hoặc LLM. |

## 7. Biên dịch và chạy từ mã nguồn

Trước tiên, tạo `config.properties` tại thư mục gốc nếu chưa có, sau đó sửa kết nối DB như mục 5.4.

**Linux/macOS:**

```bash
if [ ! -f config.properties ]; then
  cp config.properties.example config.properties
fi

mkdir -p out
javac -encoding UTF-8 -cp "lib/*" -d out $(find src -name "*.java")
```

**Windows PowerShell:**

```powershell
if (-not (Test-Path .\config.properties)) {
    Copy-Item .\config.properties.example .\config.properties
}

New-Item -ItemType Directory -Force out | Out-Null
$sources = @(Get-ChildItem -Path src -Recurse -Filter "*.java" -File |
    ForEach-Object { $_.FullName })
javac -encoding UTF-8 -cp "lib/*" -d out $sources
```

Sau khi biên dịch thành công, mở ba terminal tại thư mục gốc project và chạy lệnh phù hợp:

| Phân hệ | Linux/macOS | Windows (PowerShell/CMD) |
| --- | --- | --- |
| Server | `java -cp "out:lib/*" server.ChatServer` | `java -cp "out;lib/*" server.ChatServer` |
| Admin | `java -cp "out:lib/*" admin.Main` | `java -cp "out;lib/*" admin.Main` |
| User | `java -cp "out:lib/*" user.LoginFrame` | `java -cp "out;lib/*" user.LoginFrame` |

Nếu chạy trong IDE, cấu hình `src/` là Sources Root, thêm các JAR trong `lib/` vào dependencies và đặt working directory là thư mục gốc project. Khởi chạy lần lượt `server.ChatServer`, `admin.Main` và `user.LoginFrame`.
