# KẾ HOẠCH TRIỂN KHAI CHI TIẾT: ỨNG DỤNG ANDROID **GRAVITY REMOTE** (`mobileSetup/`)

> **Trạng thái hiện tại (đã kiểm chứng trên workspace `D:\remote-antigravity`):**
> - **Phần PC (`pcSetup/`) đã hoàn tất:** Binary `Gravity Remote Setup.exe` (Rust: `crates/core`, `crates/agent`, `crates/setup`) chạy nền qua `GravityRemoteAgent.exe --agent --tray`, lắng nghe HTTP + WebSocket tại `0.0.0.0:8765` (hoặc port tùy chỉnh trong `config.json`) với Windows Firewall Private-only rule.
> - **Thư mục `mobileSetup/`:** Hiện đang trống — sẵn sàng khởi tạo dự án Android thuần (Native Kotlin).
> - **Biểu tượng gốc trên PC:** `pcSetup/assets/app.ico` chứa đầy đủ kích thước (`16`, `32`, `48`, `64`, `128`, `256` px) với nền gradient xanh đậm `#0B142C`–`#1C3466`, viền cyan `#38BDF8`, chữ **G** trắng cùng thanh ngang và 2 vạch sóng Wi-Fi màu xanh ngọc.
> - **Môi trường build Android trên PC hiện tại (đã kiểm tra thực tế):** Đã có `Eclipse Adoptium JDK 25` và bộ `build_tools` cơ bản (`aapt2.exe`, `android.jar` API 30, `r8.jar`, `uber-apk-signer.jar`) tại `D:\embeded_sys\baitap_thonny\App_Android\build_tools`, nhưng **chưa có `ANDROID_HOME` / Android SDK cmdline-tools / Gradle / JDK 17–21**. Phase 0 sẽ thiết lập toolchain chuẩn gọn nhẹ (không cần cài Android Studio).

---

## 1. Mục tiêu sản phẩm & Phạm vi thiết kế

Xây dựng ứng dụng Android độc lập tên **`Gravity Remote`**, đóng gói thành **1 file APK duy nhất (`GravityRemote.apk`)** để người dùng **chỉ cần tải về cài là chạy ngay**, không cần cài thêm Termux, trình duyệt ngoài, hay Google Play Services:

1. **Tự động quét & phát hiện tất cả PC chạy Gravity Remote trong Wi-Fi:**
   - Tự động nhận diện dải mạng Wi-Fi hiện tại của điện thoại và quét song song tất cả các máy PC đang mở `GravityRemoteAgent` trong mạng LAN (hoạt động **ngay lập tức với `pcSetup/` hiện tại mà không cần sửa code PC**).
   - Hỗ trợ thêm ghép đôi qua **Quét mã QR** (tương thích 100% chuỗi QR `http://<ip>:<port>/?pin=<6-digits>` do `Gravity Remote Setup.exe` tạo ra), **nhập IP/Tailscale thủ công**, và sẵn sàng lắng nghe mDNS/NSD (`_gravity-remote._tcp.`) nếu PC bổ sung sau này.
2. **Điều khiển đồng thời nhiều PC & nhiều Project:**
   - Lưu danh sách nhiều PC (PC công ty, PC ở nhà, laptop...), tự kiểm tra trạng thái Online/Offline/Tailscale, giữ kết nối WebSocket đa phiên để không bỏ lỡ cảnh báo từ bất kỳ PC nào.
   - Trên mỗi PC, chuyển đổi nhanh giữa nhiều **Project** (`allowed_roots`) và nhiều **Session ACP** chạy song song.
3. **Trải nghiệm đầy đủ như Antigravity thật trên Mobile:**
   - **Gửi lệnh / Chat thời gian thực:** Nhập prompt nhiều dòng, Slash commands (`/usage`, `/plan`, `/review`, `/test`, custom macros), đính kèm rule/preset, hiện Thinking thu gọn, Tool calls, Markdown + Code block có nút Copy, nút Stop (`cancel`).
   - **Approve lệnh tức thì:** Thẻ Approve nổi bật kèm đồng hồ đếm ngược, rung cảnh báo, **Notification ưu tiên cao với 3 nút bấm trực tiếp** (**Allow Once** / **Allow Always** / **Deny**) ngay trên màn hình khóa hoặc thanh thông báo.
   - **Check Token & Check Model:** Theo dõi hạn mức quota theo từng nhóm model (`GET /api/usage`), trạng thái token xác thực (`expires_at`), chọn/đổi Model (`GET /api/models`) và Mode (`default`, `plan`, `accept-edits`, `auto`).
   - **Review thay đổi code (Git Diff):** Xem danh sách file `M`/`A`/`D` và diff tô màu xanh/đỏ trước khi phê duyệt hoặc tiếp tục.
   - **Setup như app Antigravity thật:** Cấu hình Model mặc định, Mode chạy, Custom System Rules / Instructions preset, Slash templates, chính sách thông báo & rung, cấu hình cổng quét/Tailscale cho từng PC.
4. **Đồng bộ nhận diện thương hiệu:**
   - Tên app hiển thị trên launcher Android: **`Gravity Remote`**
   - Icon app dùng trực tiếp icon từ `pcSetup/assets/app.ico` (chuyển thành Adaptive Icon chuẩn Android 8+ và Legacy Mipmap đầy đủ mật độ điểm ảnh, không bị cắt mất viền hoặc vạch sóng Wi-Fi).

---

## 2. Lựa chọn ngôn ngữ & Kiến trúc tối ưu nhất cho Android

### 2.1. Tại sao chọn **Native Kotlin + Jetpack Compose**?

| Tiêu chí | **Kotlin + Jetpack Compose (ĐỀ XUẤT)** | Java + XML / Raw `javac` | WebView Wrapper (như `web_ui` cũ) | Flutter / React Native |
| :--- | :--- | :--- | :--- | :--- |
| **Hiệu năng & mượt mà** | Tối đa (biên dịch ART native, streaming Markdown 60/120fps) | Tốt nhưng code UI dài, khó bảo trì | Kém hơn, giật khi diff/log dài, phụ thuộc WebView hệ thống | Tốt nhưng nặng runtime engine |
| **Quét Wi-Fi LAN & Đa luồng** | `Kotlin Coroutines` quét 254 IP `/24` trong `< 1.2s`, giữ nhiều WebSocket đồng thời cực gọn | Phải tự quản lý `ExecutorService` / thread phức tạp | Không tự truy cập socket/subnet/NSD trực tiếp nếu không viết cầu Java | Cần plugin bên thứ 3 cho NSD/network |
| **Chạy nền & Notification Action** | Native `ForegroundService` + `BroadcastReceiver` bấm Approve ngay trên thanh thông báo | Làm được nhưng boilerplate nhiều | Khó giữ kết nối ổn định khi tắt màn hình | Dễ bị kill service nếu cấu hình bridge phức tạp |
| **Kích thước APK** | Rất gọn (**~5–8 MB** với R8 shrink + resource shrink) | ~2–4 MB | ~1–2 MB nhưng UX hạn chế | ~18–30 MB+ |
| **Hệ sinh thái Android** | Ngôn ngữ số 1 được Google hỗ trợ chính thức cho Android | Dần kế thừa, thiếu Compose | Không phải app Android thực thụ | Cross-platform dư thừa khi chỉ nhắm Android |

**Kết luận:** **Kotlin 2.x + Jetpack Compose (Material 3)** là lựa chọn tối ưu tuyệt đối cho Android cả về tốc độ xử lý đa kết nối mạng, độ ổn định chạy nền, UX tiệm cận app Antigravity gốc, lẫn dung lượng APK nhỏ gọn.

### 2.2. Stack thư viện tối giản, ổn định, 0 phụ thuộc Google Play Services

| Thành phần | Thư viện / API | Lý do lựa chọn |
| :--- | :--- | :--- |
| **Ngôn ngữ & Async** | `Kotlin 2.x`, `kotlinx-coroutines-android`, `StateFlow` | Quản lý song song quét LAN, nhiều WebSocket, timer đếm ngược không leak memory |
| **UI** | `Jetpack Compose` + `Material 3` + `Navigation Compose` | Giao diện Dark-first mượt mà, Bottom Sheet / Modal chuẩn Android hiện đại |
| **HTTP & WebSocket** | `OkHttp 4.12` | Hỗ trợ WebSocket native, ping/pong keepalive, pool kết nối nhanh, hủy timeout chính xác |
| **JSON Serialization** | `kotlinx-serialization-json` | Nhanh, không dùng reflection nặng nề, an toàn với R8 minification |
| **Lưu trữ & Bảo mật** | `DataStore Preferences` + `Android Keystore (AES-256-GCM)` | Mã hóa `access_token` của từng PC bằng phần cứng Keystore |
| **Quét QR Offline** | `CameraX` + `ZXing Core` (pure JVM ~550 KB) | Chạy trên **100% thiết bị Android** kể cả máy không có Google Play Services |
| **Quét LAN & Chạy nền** | `ConnectivityManager`, `NsdManager`, `ForegroundService`, `NotificationCompat` | Lấy đúng IPv4/CIDR Wi-Fi hiện tại, duy trì nhận `approval_required` khi khóa máy |

---

## 3. Đối chiếu chính xác giao thức với PC (`pcSetup/`)

Mọi API và sự kiện dưới đây đã được đối chiếu trực tiếp từ mã nguồn `pcSetup/crates/agent/src/server.rs`, `session_manager.rs`, `auth.rs`, `git_service.rs`, và `core/src/agy.rs` — **hoạt động ngay với PC Agent hiện tại**:

### 3.1. REST API trên PC Agent (`http://<pc_ip>:<port>`)

| Endpoint | Auth | Payload / Query | Response JSON thực tế từ PC | Mục đích trên Mobile App |
| :--- | :---: | :--- | :--- | :--- |
| `GET /api/health` | Không | — | `{"status":"ok","agy_version":"...","host_name":"...","port":8765}` | **Auto-discovery quét Wi-Fi**, đo latency, lấy tên PC & phiên bản `agy` |
| `POST /api/pair` | Không | `{"pin":"123456"}` | `{"access_token":"...","expires_at":"RFC3339"}` (`401` sai PIN, `429` khóa 300s sau 5 lần sai) | Ghép đôi lần đầu bằng PIN 6 số hoặc QR code |
| `GET /api/projects` | Bearer | — | `{"projects":[{"id","name","path","git_branch","dirty"}]}` | Liệt kê project trong `allowed_roots`, hiện nhánh Git & trạng thái dirty |
| `GET /api/projects/{id}/diff` | Bearer | — | `{"branch":"...","files":[{"status","path"}],"diff_text":"..."}` | Xem file thay đổi & Git diff ngay trên điện thoại |
| `GET /api/models` | Bearer | — | `{"models":[{"id","name"}],"default_model":"..."}` | Lấy danh sách model thực tế từ `agy models` + model mặc định |
| `GET /api/usage` | Bearer | — | `{"cached_at":"...","parsed":{"groups":[{"name","buckets":[{"name","remaining_fraction","disabled",...}]}]},"raw_text":"..."}` | Check token / quota sử dụng các nhóm model (cache 60s trên PC) |
| `GET /api/sessions` | Bearer | — | `{"sessions":[{"id","project_id","project_name","model","mode","status","pending_approval"}]}` | Đồng bộ toàn bộ session `agy acp` đang chạy trên PC + phát hiện approval đang treo |
| `POST /api/sessions` | Bearer | `{"project_id","model"?,"mode"?}` | `{"session_id","project_id","model","mode"}` | Tạo session `agy acp` mới theo project, model, mode |
| `DELETE /api/sessions/{id}` | Bearer | — | `{"closed":bool}` | Đóng/giải phóng tiến trình `agy acp` dư thừa trên PC |

### 3.2. WebSocket Stream (`/ws/sessions/{id}?token=...&last_event_id=...`)

- **Mobile -> PC:**
  - `{"type": "prompt", "text": "..."}` — Gửi lệnh / câu hỏi cho Antigravity.
  - `{"type": "approval_response", "request_id": "...", "decision": "allow_once" | "allow_always" | "deny"}` — Trả lời yêu cầu phê duyệt.
  - `{"type": "cancel"}` — Dừng turn đang chạy (`session/cancel`).
  - `{"type": "ping"}` — Giữ kết nối sống.
- **PC -> Mobile (mỗi event đều gắn `event_id` tăng dần, hỗ trợ ReplayBuffer tối đa 500 event khi rớt Wi-Fi):**
  - `session_state` (`status`: `idle` | `running` | `closed`, `model`, `mode`)
  - `thought_delta` (`text`)
  - `text_delta` (`text`)
  - `tool_call` (`call_id`, `name`, `args`, `status`)
  - `approval_required` (`request_id`, `title`, `detail`, `options`, `timeout_seconds`)
  - `approval_resolved` (`request_id`, `decision`)
  - `turn_complete` (`finish_reason`)
  - `error` (`message`)

### 3.3. Minh bạch giới hạn hiện tại của `pcSetup/` (để thiết kế Mobile chính xác, không ảo tưởng)

1. **Chưa có mDNS/UDP discovery trên PC:** `pcSetup` hiện chỉ mở HTTP port TCP (`8765`). Giải pháp quét subnet Wi-Fi `/24` song song bằng Coroutines gọi `GET /api/health` giúp **tự động phát hiện 100% các PC đang chạy trong Wi-Fi ngay hôm nay** mà không cần sửa PC.
2. **Đổi Model / Mode giữa chừng trên session đã tạo:** Trong `pcSetup/crates/agent/src/session_manager.rs`, `create_session` lưu `model`/`mode` và truyền `--dangerously-skip-permissions` khi `mode == "auto"`; chưa có endpoint `PATCH /api/sessions/{id}`. Do đó khi người dùng đổi **Model** hoặc **Mode** trên Mobile, app sẽ cho phép **tạo nhanh phiên mới trên cùng Project** với model/mode vừa chọn (và giữ lịch sử xem lại của phiên cũ cục bộ).
3. **Cấu hình cấp hệ điều hành trên PC (`allowed_roots`, Firewall, đổi PIN, `agy acp --login`):** Hiện được quản lý qua `Gravity Remote Setup.exe` trên PC chứ chưa mở API ghi từ xa. Trên Mobile, tab **Setup** sẽ tập trung đầy đủ vào **cấu hình Antigravity Workspace/Agent phía client & session** (model mặc định, mode mặc định, custom rules/system prompt preset, slash commands, approval alerts, quản lý đa PC/Tailscale) + hiển thị thông số read-only của từng PC. *(Nếu sau này muốn sửa luôn `allowed_roots` hoặc `~/.gemini/settings.json` từ điện thoại, có thể bổ sung endpoint tùy chọn vào `pcSetup` ở giai đoạn mở rộng).*

---

## 4. Kiến trúc hệ thống & Luồng hoạt động trên Android

### 4.1. Sơ đồ tổng thể (`mobileSetup/`)

```mermaid
flowchart TB
    subgraph AndroidApp["Gravity Remote APK (Kotlin + Jetpack Compose)"]
        UI["Compose UI Screens\nPC Fleet | Workspace Chat | Git Diff | Tokens & Sessions | Antigravity Setup"]
        VM["ViewModels & StateFlow\nMulti-PC Coordinator + Session Router"]
        Scanner["LAN Auto-Discovery Engine\nWi-Fi CIDR Sweep + Saved PCs + Tailscale + NSD + QR"]
        WSRepo["Multi-Session WebSocket Hub\nOkHttp WS + last_event_id Dedupe + Backoff Reconnect"]
        Crypto["Secure Storage\nKeystore AES-GCM + DataStore"]
        BgSvc["Foreground Monitor Service\nHigh-Priority Approval Notification + Quick Actions + Vibration"]
    end

    subgraph LAN["Mang Wi-Fi LAN / Tailscale"]
        PC1["PC 1: GravityRemoteAgent\n192.168.1.25:8765"]
        PC2["PC 2: GravityRemoteAgent\n192.168.1.40:8765"]
        PC3["PC 3 (Tailscale)\n100.80.12.5:8765"]
    end

    UI <--> VM
    VM --> Scanner
    VM <--> WSRepo
    VM <--> Crypto
    WSRepo <--> BgSvc
    Scanner -->|"GET /api/health (parallel)"| PC1
    Scanner -->|"GET /api/health (parallel)"| PC2
    Scanner -->|"GET /api/health"| PC3
    WSRepo <-->|"REST + WS /ws/sessions/{id}"| PC1
    WSRepo <-->|"REST + WS /ws/sessions/{id}"| PC2
    WSRepo <-->|"REST + WS /ws/sessions/{id}"| PC3
```

### 4.2. Cơ chế tự động kiểm tra Gravity Remote PC trong Wi-Fi

```mermaid
sequenceDiagram
    participant App as Gravity Remote App
    participant Net as Android ConnectivityManager
    participant Saved as Saved PCs (DataStore)
    participant LAN as Wi-Fi Subnet (/24)

    App->>Net: Lấy link IPv4 + prefixLength + trạng thái Wi-Fi
    par Tier 0 (0-150ms)
        App->>Saved: Đọc danh sách PC đã ghép đôi (LAN URL + Tailscale URL)
        App->>LAN: Probe song song GET /api/health tới tất cả PC đã lưu
    and Tier 1 (150-1200ms)
        App->>LAN: Quét 254 IP subnet với Semaphore(64), timeout 350ms
        Note right of LAN: Kiểm tra JSON có status="ok", host_name, agy_version
    end
    App->>App: Gộp kết quả theo host_name + ip:port (Paired / Need PIN / Offline)
    App->>App: Tự động kết nối lại WS các session đang mở của PC Online
```

**Xử lý các tình huống mạng thực tế khi quét Wi-Fi:**
- **PC đổi IP động (DHCP):** Khi quét thấy một IP mới trả về cùng `host_name` và `port` của một PC đã từng ghép đôi, app tự kiểm tra token cũ qua `GET /api/sessions` — nếu `200 OK` thì **tự cập nhật IP mới âm thầm**, người dùng không cần nhập lại PIN!
- **Nhiều mạng/adapter:** Nếu không có Wi-Fi (đang dùng 4G/5G + Tailscale), tự bỏ qua quét `/24` cục bộ và ưu tiên probe `tailscaleBaseUrl` (`100.64.x.x`) của các PC đã lưu.
- **Port tùy chỉnh:** Mặc định quét `8765`, đồng thời cho phép người dùng thêm danh sách port phụ (ví dụ `8766`, `9000`) trong Setup nếu chạy nhiều instance/máy đổi port.
- **Tối ưu tốc độ & pin:** Chỉ quét khi mở tab PCs / khởi động app / bấm nút Scan / chuyển mạng Wi-Fi; không spam quét nền gây hao pin.

### 4.3. Quản lý đa PC, đa Project & Approval Notification

```mermaid
stateDiagram-v2
    [*] --> Disconnected
    Disconnected --> Connecting: User chon PC/Session hoac Auto-resume
    Connecting --> Streaming: WS Open + Replay missed events (last_event_id)
    Streaming --> WaitingApproval: Nhan approval_required
    WaitingApproval --> Streaming: User bam Allow/Deny (UI hoac Notification)
    WaitingApproval --> Streaming: Timeout 300s -> Nhan approval_resolved(deny)
    Streaming --> Reconnecting: Mat Wi-Fi / Tat man hinh
    Reconnecting --> Connecting: Exponential Backoff (1s -> 2s -> 4s -> 5s)
```

- **Multi-PC Event Multiplexer:** App cho phép ghim tối đa nhiều session hoạt động cùng lúc (ví dụ PC-A đang chạy refactor project X, PC-B đang chạy test project Y).
- **Cross-PC Alert Banner:** Khi bạn đang xem PC-A mà PC-B phát `approval_required`, app:
  1. Rung cảnh báo + phát âm thông báo (nếu bật).
  2. Hiện **Floating Banner** ở cạnh trên màn hình: *"PC-B (Project Y) cần duyệt: `pytest -q` [Xem ngay]"*.
  3. Đẩy Android Notification ưu tiên cao kèm 3 nút hành động (**Allow Once** / **Always** / **Deny**) hoạt động trực tiếp qua `ApprovalActionReceiver` ngay cả khi màn hình đang tắt!

---

## 5. Thiết kế giao diện & Tính năng chi tiết (5 Màn hình chuẩn Antigravity)

### Bảng màu đồng bộ với `pcSetup` (`Gravity Remote Setup`)
- **Canvas Background:** `#080D1A` | **Card Surface:** `#10182B` | **Elevated Surface:** `#16213A`
- **Border:** `#253456` | **Text Primary:** `#E2E8F0` | **Text Muted:** `#94A3B8`
- **Primary Accent (Gravity Cyan):** `#38BDF8` / `#0284C7`
- **Semantic:** Pass/Allow `#22C55E` | Warning/Plan/Approval `#F59E0B` | Danger/Deny `#EF4444`

### 5.1. Màn hình 1: **PC Radar & Fleet** (Quét Wi-Fi & Quản lý nhiều PC)
- **Header:** Logo icon Gravity Remote + Trạng thái Wi-Fi hiện tại (SSID/Subnet IP) + Nút **Quét lại Wi-Fi** + Nút **Quét QR** + Nút **Thêm thủ công**.
- **Thanh tiến trình quét:** Radar animation gọn nhẹ khi đang quét (`Đang quét 192.168.1.0/24 · 142/254`).
- **Danh sách PC phát hiện & đã lưu:**
  - **Card từng PC:**
    - Chấm trạng thái (Xanh: Sẵn sàng | Vàng: Chưa ghép đôi / Hết hạn token | Xám: Offline).
    - Tên máy (`host_name`), IP LAN (`192.168.1.25:8765`), Tailscale IP (nếu có), Ping (`8 ms`), phiên bản `agy` (`agy_version`).
    - Badge số session đang mở & cảnh báo approval đang chờ (nếu có).
    - Nút hành động nhanh: **Mở Workspace** (nếu đã pair) / **Ghép đôi PIN** (nếu chưa pair) / **Menu** (Đổi tên gợi nhớ, Thêm Tailscale URL, Test `/api/health`, Xóa).
- **Modal Ghép đôi (Pair Sheet):**
  - Nhập 6 chữ số PIN (ô OTP 6 ký tự lớn dễ bấm), hiện đếm ngược nếu dính rate-limit `429` (khóa 300s sau 5 lần sai).
  - Nút chuyển nhanh sang Camera Quét QR (tự điền URL + PIN và auto-pair ngay sau khi quét thành công `http://ip:port/?pin=123456`).

### 5.2. Màn hình 2: **Agent Workspace** (Điều khiển như Antigravity thật)
- **Context Bar (trên cùng):**
  - **PC Switcher Pill:** Đổi nhanh giữa các PC đang online.
  - **Project Switcher Pill:** Danh sách project từ `/api/projects`, hiện nhánh Git (`main`) và chấm vàng nếu `dirty`. Hỗ trợ tìm kiếm & ghim project hay dùng.
  - **Session Switcher Pill:** Chuyển nhanh giữa nhiều session đang chạy trên PC hiện tại hoặc bấm `+ New Session`.
- **Antigravity Control Strip (ngay dưới Context Bar):**
  - **Model Chip:** Hiện model hiện tại (VD: `Gemini 4 Hydrogen (High)`) -> Chạm để mở **Model Picker Sheet** (tìm kiếm, phân nhóm, gắn dấu default).
  - **Mode Chip:** Hiện mode (`default`, `plan`, `accept-edits`, `auto`) với màu nhận diện riêng -> Chạm để mở **Mode Picker Sheet** giải thích rõ hành vi phân quyền từng chế độ.
  - **Presets / Rules Chip:** Bật/tắt nhanh bộ quy tắc prompt cục bộ (VD: *Concise*, *Vietnamese*, *Verify with tests*).
- **Chat Stream Feed:**
  - Tin nhắn User (hỗ trợ nhấn giữ Copy / Reuse prompt).
  - **Thinking Block (`thought_delta`):** Card có thể bấm mở/thu gọn, hiện hiệu ứng đang suy nghĩ theo thời gian thực.
  - **Tool Call Timeline (`tool_call`):** Hiện tên công cụ, icon trạng thái (`running` / `completed` / `error`), bấm để xem JSON `rawInput`.
  - **Assistant Markdown Renderer (`text_delta`):** Render chuẩn heading, bold/italic, danh sách, bảng, inline code, và **Code Block tô nền tối có cuộn ngang + nút Copy 1 chạm**.
- **Sticky Approval Card (ghim nổi trên Composer khi có `approval_required`):**
  - Viền hổ phách phát sáng nhẹ + đồng hồ đếm ngược (`300s`).
  - Phân tích thông minh nội dung `detail` JSON từ ACP (`toolCall.title`, command/file path, args) để hiển thị sạch sẽ, dễ đọc trên màn hình nhỏ (kèm nút "Xem JSON gốc").
  - 3 nút to chuẩn ngón tay: **Allow Once** (Xanh lá), **Allow Always** (Xanh dương), **Deny** (Đỏ).
- **Composer Bar (dưới cùng):**
  - Nút **`/` (Slash Commands & Snippets):** Chèn nhanh `/usage`, `/plan`, `/review`, `/test`, hoặc snippet tùy chỉnh của người dùng.
  - Ô nhập prompt nhiều dòng tự giãn chiều cao + nút **Micro (Voice-to-Text)** của Android để đọc lệnh bằng giọng nói khi rảnh tay.
  - Nút **Gửi** (hoặc **Stop** màu đỏ khi agent đang `running` để gửi `cancel`).

### 5.3. Màn hình 3: **Changes & Git Diff**
- Chọn Project hiện tại, hiện **Branch hiện tại** + nút Refresh.
- Danh sách file thay đổi (`M`, `A`, `D`, `??`) dạng chip/card gọn; **chạm vào tên file để cuộn ngay tới đoạn diff của file đó**.
- Diff viewer font monospace, tô màu nền từng dòng: `+` xanh lá, `-` đỏ, `@@ ... @@` xanh cyan; hỗ trợ nút bật/tắt **Word Wrap** (xuống dòng hay cuộn ngang) để đọc code thoải mái trên điện thoại.

### 5.4. Màn hình 4: **Tokens, Models & Sessions**
- **Khối 1 — Token & Quota Usage (`/api/usage`):**
  - Hiển thị thời điểm cache gần nhất (`cached_at`) và nút Refresh.
  - Render từng nhóm `parsed.groups[]` và từng `bucket`: thanh tiến trình % `remaining_fraction`, badge trạng thái (`disabled` hoặc `% còn lại`), thông tin reset nếu có trong JSON, và phần **Raw `/usage` Output** có thể mở rộng khi cần đối chiếu.
- **Khối 2 — Models khả dụng (`/api/models`):**
  - Danh sách đầy đủ các model PC đang hỗ trợ + nút *"Dùng cho Session mới"*.
- **Khối 3 — Phiên ACP đang chạy (`/api/sessions`):**
  - Hiển thị tất cả session đang sống trên PC (và tab lọc *"Tất cả PC"*), trạng thái (`running` / `idle`), cảnh báo nếu session nào đang treo chờ Approve, nút **Chuyển tới** hoặc **Đóng (`DELETE`)**.
- **Khối 4 — Token kết nối (`Bearer Auth`):**
  - Thời hạn token (`expires_at`), nút **Ghép đôi lại (Re-pair)** hoặc **Đăng xuất PC**.

### 5.5. Màn hình 5: **Antigravity Setup & Settings**
- **Hồ sơ Antigravity trên Mobile:**
  - Chọn **Default Mode**, **Default Model ưu tiên** (khớp theo danh sách PC trả về hoặc fallback).
  - **Custom Rules / Prompt Presets:** Cho phép tạo nhiều rule preset (tương tự `AGENTS.md` / custom instructions), chọn tự động đính kèm vào prompt đầu phiên hoặc bật/tắt nhanh trong Composer.
  - **Slash Command Library:** Thêm/sửa/xóa các lệnh tắt cá nhân.
- **Thông báo & Bảo vệ kết nối:**
  - Bật/tắt **Background Monitor Service** (`ForegroundService`) để nhận cảnh báo Approve khi app chạy nền / tắt màn hình.
  - Rung khi có `approval_required`, rung nhẹ khi `turn_complete`, âm thanh thông báo.
  - Cỡ chữ code/chat, giữ sáng màn hình khi đang stream.
- **Mạng & Khám phá Wi-Fi:**
  - Danh sách cổng quét LAN (mặc định `8765`), timeout quét (mặc định `350ms`), bật/tắt tự quét khi mở app.
  - Bảng thông số PC đang kết nối (`host_name`, `agy_version`, URL LAN, URL Tailscale) + hướng dẫn rõ các cài đặt cấp hệ điều hành (`allowed_roots`, Firewall, đổi PIN, Google Login) thực hiện trên `Gravity Remote Setup.exe` của PC.

---

## 6. Đồng bộ Icon & Cấu trúc dự án (`mobileSetup/`)

### 6.1. Kế thừa chính xác Icon từ PC (`pcSetup/assets/app.ico`)
- Trong Phase 0, viết script PowerShell/Python chuyển frame `256x256` của `pcSetup/assets/app.ico` sang bộ tài nguyên Android:
  - `res/mipmap-mdpi/ic_launcher.png` (`48x48`)
  - `res/mipmap-hdpi/ic_launcher.png` (`72x72`)
  - `res/mipmap-xhdpi/ic_launcher.png` (`96x96`)
  - `res/mipmap-xxhdpi/ic_launcher.png` (`144x144`)
  - `res/mipmap-xxxhdpi/ic_launcher.png` (`192x192`)
  - `res/mipmap-anydpi-v26/ic_launcher.xml` + `ic_launcher_round.xml` (Adaptive Icon chuẩn Android: tách nền gradient `#0B142C -> #1C3466` và foreground icon đặt vừa vùng an toàn `66%` trung tâm `108dp` để mọi launcher tròn/vuông bo góc đều hiển thị nguyên vẹn vạch sóng Wi-Fi và chữ G).
- `AndroidManifest.xml`: `android:label="Gravity Remote"`.

### 6.2. Cấu trúc thư mục dự án trong `mobileSetup/`

```text
D:\remote-antigravity\mobileSetup\
├── PLAN.md                              # Tài liệu kế hoạch chi tiết (file này)
├── build_apk.ps1                        # Script 1 chạm: kiểm tra SDK, test, build & copy GravityRemote.apk
├── gradlew.bat / gradlew / gradle/      # Gradle Wrapper chuẩn
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
└── app/
    ├── build.gradle.kts                 # Kotlin, Compose BOM, OkHttp, Serialization, DataStore, CameraX+ZXing
    ├── proguard-rules.pro               # Giữ nguyên kotlinx-serialization & OkHttp rules khi R8 minify
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml      # Permissions (INTERNET, CAMERA, VIBRATE, POST_NOTIFICATIONS, FOREGROUND_SERVICE)
        │   ├── res/
        │   │   ├── mipmap-*/            # Icon trích xuất từ pcSetup/assets/app.ico
        │   │   ├── drawable/            # Adaptive icon background/foreground + notification icon
        │   │   ├── values/strings.xml   # app_name = "Gravity Remote"
        │   │   └── xml/network_security_config.xml  # Cho phép HTTP/WS nội bộ LAN & Tailscale
        │   └── java/com/gravity/remote/
        │       ├── GravityRemoteApp.kt
        │       ├── MainActivity.kt
        │       ├── data/
        │       │   ├── model/           # DTO khớp 1:1 với pcSetup (Health, Pair, Project, Diff, Model, Usage, Session, WsEvent)
        │       │   ├── local/           # PcProfileStore (DataStore + Keystore AES-GCM), SetupPrefs, PromptTemplates
        │       │   └── remote/          # GravityApiClient (OkHttp), WsSessionClient (replay + backoff), MultiPcRegistry
        │       ├── discovery/
        │       │   ├── LanScanner.kt    # Phát hiện CIDR Wi-Fi + quét song song /api/health
        │       │   ├── NsdHelper.kt     # Tùy chọn lắng nghe mDNS _gravity-remote._tcp.
        │       │   └── QrPayloadParser.kt # Parse URL + 6-digit PIN từ QR của pcSetup
        │       ├── service/
        │       │   ├── AgentMonitorService.kt    # ForegroundService giữ WS đa PC khi chạy nền
        │       │   ├── ApprovalNotifier.kt       # Channel ưu tiên cao + Rung + Action buttons
        │       │   └── ApprovalActionReceiver.kt # Xử lý bấm Allow/Deny từ Notification
        │       └── ui/
        │           ├── theme/           # Dark Antigravity Palette (#080D1A, #10182B, #38BDF8)
        │           ├── components/      # MarkdownText, DiffViewer, ApprovalCard, ModelSheet, ModeSheet, QrScannerDialog
        │           ├── screens/
        │           │   ├── PcFleetScreen.kt      # Radar Wi-Fi + Multi-PC cards + Pair dialog
        │           │   ├── WorkspaceScreen.kt    # Chat + Thinking + ToolCall + Composer + Sticky Approval
        │           │   ├── DiffScreen.kt         # File changes + Color Git Diff
        │           │   ├── QuotaSessionsScreen.kt# Check Token/Quota + Models + Multi-Session manager
        │           │   └── SetupScreen.kt        # Antigravity Presets, Rules, Notification, Network config
        │           └── navigation/      # Bottom bar + Cross-PC Floating Approval Banner
        └── test/                        # Unit tests (MockWebServer, WS Replay, PIN 429, LanScanner, QR parser)
```

---

## 7. Lộ trình triển khai từng bước (Phased Roadmap)

### Phase 0: Chuẩn bị Toolchain Build APK & Đồng bộ Icon (`mobileSetup/`)
1. Kiểm tra & thiết lập môi trường build Android gọn nhẹ trên Windows (không cần cài Android Studio nặng):
   - Kiểm tra phiên bản JDK phù hợp cho AGP 8.x (cài đặt portable/winget **JDK 17 hoặc JDK 21** nếu AGP chưa hỗ trợ JDK 25 đang có sẵn).
   - Cài đặt **Android Command-Line Tools** vào `%LOCALAPPDATA%\Android\Sdk` (chỉ tải `platforms;android-35`, `build-tools;35.0.0`, `platform-tools`), tạo Gradle Wrapper.
2. Trích xuất icon từ `pcSetup/assets/app.ico` tạo đầy đủ `mipmap-*` và Adaptive Icon XML, thiết lập tên app `Gravity Remote`.

### Phase 1: Khung dự án Kotlin, Data Layer & Bảo mật
1. Khởi tạo Gradle project (`com.gravity.remote`, `minSdk = 26`, `targetSdk = 35`), cấu hình Compose BOM, Material 3, OkHttp, Kotlinx Serialization, DataStore, CameraX + ZXing.
2. Định nghĩa đầy đủ data models ánh xạ chính xác JSON của `pcSetup` (`HealthResponse`, `PairResponse`, `ProjectDto`, `DiffResponse`, `ModelsResponse`, `UsageResponse`, `SessionSummaryDto`, `WsIncomingEvent`, `WsOutgoingCommand`).
3. Implement `CryptoTokenVault` (Android Keystore AES-GCM) + `PcProfileRepository` hỗ trợ lưu trữ nhiều PC và đồng bộ cấu hình Antigravity cục bộ.

### Phase 2: Bộ quét Wi-Fi LAN (`LanScanner`), QR Pairing & Multi-PC Client
1. Implement `LanScanner`: lấy IPv4/CIDR từ `ConnectivityManager`, probe song song Tier 0 (PC đã lưu + Tailscale) và Tier 1 (quét subnet `/24` với `Semaphore(64)`, timeout `350ms`) gọi `GET /api/health`.
2. Implement `GravityApiClient`: xử lý đầy đủ `401` (token hết hạn), `429` (lockout PIN 5 lần), path encoding, và auto-update LAN IP khi PC đổi DHCP nhưng giữ nguyên `host_name`.
3. Implement `QrPayloadParser` + màn hình Quét QR CameraX/ZXing (tự trích `baseUrl` và `pin` từ QR của `Gravity Remote Setup.exe`).

### Phase 3: Multi-Session WebSocket Engine, Replay & Chạy nền
1. Implement `WsSessionClient`: giữ `lastEventId`, auto-reconnect exponential backoff (`1s -> 2s -> 5s`), dedupe event khi server replay, đồng bộ `pending_approval` khi mới nối lại.
2. Implement `MultiPcCoordinator`: quản lý đồng thời kết nối tới nhiều PC và nhiều session, phát sự kiện cảnh báo chéo PC (`crossPcPendingApprovals`).
3. Implement `AgentMonitorService` (`ForegroundService`) + `ApprovalNotifier` + `ApprovalActionReceiver` để gửi thông báo kèm nút **Allow Once / Allow Always / Deny** và rung khi app ở nền/tắt màn hình.

### Phase 4: Giao diện Jetpack Compose (5 màn hình chuẩn Antigravity)
1. **PC Fleet & Radar Screen:** Hiệu ứng radar quét Wi-Fi, badge trạng thái từng PC, Pair PIN/QR modal, chỉnh sửa Tailscale/port.
2. **Workspace Chat Screen:** Context bar (PC/Project/Session), thanh Model & Mode, Composer + Slash commands + Voice input + Stop, stream Thinking/ToolCall/Markdown+Code, Sticky Approval Card với countdown live.
3. **Git Diff Screen:** Danh sách file thay đổi + click nhảy tới hunk + tô màu diff.
4. **Tokens, Models & Sessions Screen:** Progress bar quota theo từng bucket (`/api/usage`), danh sách model (`/api/models`), quản lý & chuyển nhanh nhiều session (`/api/sessions`), thông tin auth token.
5. **Antigravity Setup Screen:** Custom Rules/Presets, Slash snippets, cấu hình thông báo/rung, cấu hình cổng quét LAN & thông tin host PC.

### Phase 5: Kiểm thử toàn diện & Đóng gói `GravityRemote.apk`
1. **Unit & Integration Tests (`./gradlew testDebugUnitTest`):**
   - Dùng `OkHttp MockWebServer` kiểm tra đủ các kịch bản: Pair thành công, Pair sai 5 lần trả `429`, Token hết hạn trả `401`, WebSocket rớt mạng reconnect với `last_event_id` không mất/lặp chữ, Approval timeout `300s`, `LanScanner` sinh đúng dải IP `/24`, `QrPayloadParser` parse đúng URL+PIN.
2. **Build & Verify APK (`build_apk.ps1`):**
   - Build APK hoàn chỉnh (`assembleRelease` ký bằng keystore release/debug cố định hoặc `assembleDebug`), xuất ra `mobileSetup/GravityRemote.apk`.
   - Kiểm tra file APK bằng `aapt2 dump badging` / `apksigner verify`: xác nhận `application-label:'Gravity Remote'`, có icon đầy đủ, quyền hợp lệ, dung lượng gọn nhẹ.
3. **Kiểm thử thực tế End-to-End qua Wi-Fi với `GravityRemoteAgent.exe` trên PC:**
   - Mở `Gravity Remote.apk` trên điện thoại -> tự quét thấy PC đang chạy trong Wi-Fi -> quét QR/nhập PIN -> duyệt danh sách Project -> gửi lệnh yêu cầu chạy shell command -> nhận notification/rung & bấm Approve -> kiểm tra Diff, Check `/usage` token, đổi Model/Mode, tắt Wi-Fi 10 giây rồi bật lại xác nhận không mất stream.

---

## 8. Nâng cấp v1.1 — Quản lý Project Desktop, Quick Switcher, Contrast & Hiệu năng Mobile

### 8.1. Giao diện & Quản lý đa Desktop / Project / Conversation
- **`ProjectManagerSheet` (`ui/components/ProjectManagerSheet.kt`):**
  - Thêm mới project theo đường dẫn trên PC (tùy chọn tạo thư mục + `git init`), sửa tên/đường dẫn/model mặc định/mode mặc định, ghim project lên đầu danh sách, gỡ project, và quét trực tiếp các workspace từ **Antigravity Desktop** (`GET /api/desktop/projects`) để nhập 1 chạm.
- **`QuickSwitcherSheet` (`ui/components/QuickSwitcherSheet.kt`) & Attribution Ribbon (`WorkspaceScreen.kt`):**
  - Chạm nút **⚡ Chuyển nhanh** trên thanh tiêu đề hoặc thanh ngữ cảnh phía trên chat để chuyển tức thì giữa các **Desktop (PC)**, **Project**, và **Conversation**.
  - Mọi hội thoại trong `QuickSwitcherSheet`, `HistoryDrawerContent`, `QuotaSessionsScreen` (mục **Phiên ACP đang mở**), và `WorkspaceScreen` đều gắn nhãn phân biệt rõ ràng: **`DesktopIdentityBadge`** (màu nhận diện riêng từng PC), nhãn **Project + Git branch**, và **`OriginSourceBadge`** (**Desktop** từ `--app-data-dir antigravity`, **CLI**, hoặc **Mobile**).
- **Cách ly ngữ cảnh đa PC / đa Project (`MultiPcCoordinator.kt`):**
  - Ghi nhớ `lastSessionByScope` theo cặp `pcId:projectId` khi chuyển đổi qua lại giữa các Desktop/Project để không bao giờ rò lịch sử chat của project cũ sang project mới.

### 8.2. Khắc phục Contrast UI (WCAG Light & Dark)
- **`Theme.kt` & `GravityComponents.kt`:** Chuẩn hóa bảng màu semantic với các cặp nền/chữ/viền có độ tương phản cao (`okContainer`/`onOkContainer`, `warnContainer`/`onWarnContainer`, `dangerContainer`/`onDangerContainer`, `infoContainer`/`onInfoContainer`, `accentContainer`/`onAccentContainer`, `snackbarBg`/`snackbarText`).
- **`GravitySwitch`**: Thay toàn bộ Material `Switch` mặc định trong `SetupScreen` bằng `GravitySwitch` với màu track/thumb/border rõ ràng khi Bật lẫn khi Tắt trên cả chế độ Sáng và Tối.
- **Thông báo & Banner:** Đồng bộ độ tương phản cao cho `SnackbarHost`, banner cảnh báo Approve chéo PC trong `MainActivity`, `ApprovalBannerCard`, `SystemNotice`, và các hộp trạng thái kiểm tra cập nhật trong `SetupScreen`.

### 8.3. Tối ưu triệt để hiện tượng giật/khựng (60/120fps)
- **Không giải mã AES-GCM thừa:** `.distinctUntilChanged()` trong `AppPreferencesRepository` ngăn giải mã lại Keystore khi chỉ đổi theme/slider.
- **Không spam Notification:** `.distinctUntilChanged()` trong `AgentMonitorService` chỉ cập nhật notification khi `(activeCount, pendingCount)` thực sự thay đổi.
- **Quét LAN & NSD nhẹ hơn:** Cache `OkHttpClient` theo `timeoutMs` trong `GravityApiClient`, khử trùng lặp `reconcileOnlineSavedPc` trong `MultiPcCoordinator`, và tuần tự hóa `NsdManager.resolveService` trong `NsdHelper`.
- **Chat Stream & Scrolling mượt:** Tách `WorkspaceComposer` tránh recompose danh sách chat khi gõ phím; tắt `SelectionContainer` trong `MarkdownCodeView` lúc `isStreaming = true`; smart auto-scroll chỉ bám đáy khi người dùng đang ở cuối chat (kèm nút **Xuống cuối ↓**); pre-classify `DiffLine` + ổn định `LazyColumn` key trong `DiffScreen` và `HistoryDrawer`; tắt animation `rememberInfiniteTransition` trong `PcFleetScreen` khi không quét.
