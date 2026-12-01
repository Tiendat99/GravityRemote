## Mô tả thay đổi
<!-- Tóm tắt ngắn gọn vấn đề và giải pháp -->

## Thành phần ảnh hưởng
- [ ] PC App (`pcSetup/`)
- [ ] Android App (`mobileSetup/`)
- [ ] Tài liệu / Cấu hình repo (`README.md`, `.github/`, `PLAN.md`, ...)

## Checklist trước khi merge
- [ ] `cargo test --workspace` pass (nếu sửa `pcSetup/`)
- [ ] `./gradlew testDebugUnitTest --no-daemon` pass (nếu sửa `mobileSetup/`)
- [ ] Không commit khóa ký (`*.jks`, `keystore.properties`), `local.properties`, `tokens.json`, hay file binary build (`*.exe`, `*.apk`)
