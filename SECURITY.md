# Security Policy

**English** | [Tiếng Việt](#chính-sách-bảo-mật-tiếng-việt)

## Scope & Sensitive Data

Gravity Remote controls AI coding sessions (Antigravity, Claude Code & OpenAI Codex) on a Windows PC over Direct LAN, Embedded Iroh E2EE mTLS, or Tailscale. When contributing or configuring the project, always ensure:

- **Never commit** Android signing keys (`*.jks`, `*.keystore`, `keystore.properties`), personal SDK paths (`local.properties`), authentication tokens, VAPID keys, or DPAPI blobs (`tokens.json`, `tokens.dpapi`, `pc_identity.dpapi`, `vapid.json`, `push_subscriptions.dpapi`), or private keys (`*.pem`, `*.key`).
- Build artifacts (`*.exe`, `*.apk`, `pcSetup/*.WebView2/`) must stay out of Git (already excluded in [`.gitignore`](./.gitignore)).
- Runtime security boundaries enforced in `v2.3.0`: the In-App Streamable-HTTP MCP server binds exclusively to loopback `127.0.0.1:0` with `Origin` rejection (`403`), `Host` pinning, 32-byte constant-time Bearer leases, and sub-agent tool restrictions; **FR-34 Provenance Gate** blocks Tier 2 Time Machine file rewinds (`409 Conflict`) whenever touched files are unclassified or diverged on disk unless explicitly overridden.

## Reporting a Vulnerability

If you discover a vulnerability involving PIN/token authentication, WebSocket handling, path traversal in the file/git API, or sensitive data exposure:

1. **Do not** open a public GitHub Issue containing exploit details.
2. Report it privately to the repository maintainer via GitHub Security Advisories or the maintainer's contact email, including reproduction steps and impact assessment.

---

# Chính Sách Bảo Mật (Tiếng Việt)

## Phạm vi & Dữ liệu nhạy cảm

Gravity Remote điều khiển các phiên lập trình AI (Antigravity, Claude Code & OpenAI Codex) trên PC Windows thông qua mạng LAN, Embedded Iroh E2EE mTLS hoặc Tailscale. Khi đóng góp hoặc cấu hình dự án, luôn đảm bảo:

- **Không bao giờ commit** khóa ký Android (`*.jks`, `*.keystore`, `keystore.properties`), SDK path cá nhân (`local.properties`), token xác thực, khóa VAPID hoặc tệp DPAPI (`tokens.json`, `tokens.dpapi`, `pc_identity.dpapi`, `vapid.json`, `push_subscriptions.dpapi`), hoặc private keys (`*.pem`, `*.key`).
- Các file build artifact (`*.exe`, `*.apk`, `pcSetup/*.WebView2/`) phải nằm ngoài Git (đã được loại trừ trong [`.gitignore`](./.gitignore)).
- Ranh giới bảo mật runtime bổ sung từ `v2.3.0`: In-App Streamable-HTTP MCP server chỉ bind loopback `127.0.0.1:0` kèm chặn `Origin` (`403`), kiểm tra `Host`, Bearer token 32-byte so sánh constant-time và giới hạn tool cho sub-agent; **FR-34 Provenance Gate** chặn rewind tệp Tier 2 (`409 Conflict`) khi phát hiện tệp không rõ nguồn gốc hoặc đã bị chỉnh sửa ngoài phiên trừ khi xác nhận ghi đè.

## Báo cáo lỗ hổng bảo mật

Nếu bạn phát hiện lỗ hổng liên quan đến xác thực PIN/token, WebSocket, path traversal trong API file/git, hoặc rò rỉ thông tin nhạy cảm:

1. **Không** mở public GitHub Issue chứa exploit chi tiết.
2. Hãy báo cáo riêng cho maintainer của repository qua GitHub Security Advisories hoặc email liên hệ trong hồ sơ maintainer, kèm mô tả tái hiện và mức độ ảnh hưởng.
