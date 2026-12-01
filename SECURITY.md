# Security Policy

## Scope & Sensitive Data

Gravity Remote điều khiển phiên Antigravity trên PC Windows thông qua mạng LAN hoặc Tailscale. Khi đóng góp hoặc cấu hình dự án, luôn đảm bảo:

- **Không bao giờ commit** khóa ký Android (`*.jks`, `*.keystore`, `keystore.properties`), SDK path cá nhân (`local.properties`), token xác thực (`tokens.json`), hoặc private keys (`*.pem`, `*.key`).
- Các file build artifact (`*.exe`, `*.apk`, `pcSetup/*.WebView2/`) phải nằm ngoài Git (đã được loại trừ trong `.gitignore`).

## Reporting a Vulnerability

Nếu bạn phát hiện lỗ hổng liên quan đến xác thực PIN/token, WebSocket, path traversal trong API file/git, hoặc rò rỉ thông tin nhạy cảm:

1. **Không** mở public GitHub Issue chứa exploit chi tiết.
2. Hãy báo cáo riêng cho maintainer của repository qua GitHub Security Advisories hoặc email liên hệ trong hồ sơ maintainer, kèm mô tả tái hiện và mức độ ảnh hưởng.
