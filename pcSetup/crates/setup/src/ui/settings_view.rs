use gpui::{div, prelude::*, px, Context, FontWeight, IntoElement, SharedString};

use gravity_remote_core::CheckStatus;

use super::app_state::{BackendCommand, UpdateBannerState};
use super::theme::GpuiTheme;
use super::GravitySetupApp;

struct TogglePillSpec {
    id: &'static str,
    label: &'static str,
    desc: &'static str,
    active: bool,
    on_label: &'static str,
    off_label: &'static str,
}

fn toggle_pill(
    spec: TogglePillSpec,
    theme: GpuiTheme,
    on_click: impl Fn(&mut GravitySetupApp, &mut Context<GravitySetupApp>) + 'static,
    cx: &mut Context<GravitySetupApp>,
) -> impl IntoElement {
    div()
        .flex()
        .items_center()
        .justify_between()
        .gap(px(12.0))
        .p(px(12.0))
        .rounded(px(14.0))
        .bg(theme.elevated_bg)
        .border_1()
        .border_color(theme.border)
        .child(
            div()
                .flex_1()
                .flex()
                .flex_col()
                .gap(px(2.0))
                .child(
                    div()
                        .text_size(px(13.0))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(theme.text_primary)
                        .child(spec.label),
                )
                .child(
                    div()
                        .text_size(px(11.5))
                        .text_color(theme.text_secondary)
                        .child(spec.desc),
                ),
        )
        .child(
            div()
                .id(spec.id)
                .px(px(12.0))
                .py(px(6.0))
                .rounded(px(99.0))
                .cursor_pointer()
                .bg(if spec.active {
                    theme.primary_btn_bg
                } else {
                    theme.card_bg
                })
                .border_1()
                .border_color(theme.border)
                .text_size(px(12.0))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(if spec.active {
                    theme.primary_btn_fg
                } else {
                    theme.text_secondary
                })
                .on_click(cx.listener(move |this, _, _, cx| on_click(this, cx)))
                .child(if spec.active {
                    spec.on_label
                } else {
                    spec.off_label
                }),
        )
}

pub fn render_security_view(
    app: &GravitySetupApp,
    theme: GpuiTheme,
    cx: &mut Context<GravitySetupApp>,
) -> impl IntoElement {
    let is_vi = app.is_vi();
    let cfg = app.snapshot.as_ref().map(|s| s.config.clone());
    let paused = cfg.as_ref().map(|c| c.remote.remote_paused).unwrap_or(false);
    let allow_lan = cfg.as_ref().map(|c| c.remote.allow_lan).unwrap_or(true);
    let auto_start = cfg.as_ref().map(|c| c.auto_start).unwrap_or(true);
    let keep_awake = cfg.as_ref().map(|c| c.keep_awake).unwrap_or(false);
    let gaming_auto = cfg.as_ref().map(|c| c.gaming_mode_auto).unwrap_or(true);
    let gaming_manual = cfg.as_ref().map(|c| c.gaming_mode_manual).unwrap_or(false);
    let ts_serve = app.snapshot.as_ref().map(|s| s.tailscale_serve.clone());
    let ts_active = ts_serve.as_ref().map(|t| t.serve_active).unwrap_or(false);
    let ts_installed = ts_serve.as_ref().map(|t| t.installed).unwrap_or(false);
    let port_draft = app.port_draft;

    // 1. Port Card (- / + & preset pills, zero manual IP/PIN clutter)
    let port_card = div()
        .flex()
        .flex_col()
        .gap(px(12.0))
        .p(px(18.0))
        .rounded(px(18.0))
        .bg(theme.card_bg)
        .border_1()
        .border_color(theme.border)
        .child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .gap(px(2.0))
                        .child(
                            div()
                                .text_size(px(15.0))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.text_primary)
                                .child(if is_vi {
                                    "Cổng lắng nghe Host (Port)"
                                } else {
                                    "Host Listening Port"
                                }),
                        )
                        .child(
                            div()
                                .text_size(px(12.0))
                                .text_color(theme.text_secondary)
                                .child(if is_vi {
                                    "Chỉnh bằng +/- hoặc chọn preset nhanh rồi bấm Áp dụng"
                                } else {
                                    "Adjust with +/- or pick a preset, then click Apply"
                                }),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(6.0))
                        .child(
                            div()
                                .id("btn_port_dec")
                                .px(px(11.0))
                                .py(px(6.0))
                                .rounded(px(10.0))
                                .cursor_pointer()
                                .bg(theme.elevated_bg)
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(13.0))
                                .font_weight(FontWeight::BOLD)
                                .text_color(theme.text_primary)
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.port_draft = this.port_draft.saturating_sub(1).max(1024);
                                    cx.notify();
                                }))
                                .child("-"),
                        )
                        .child(
                            div()
                                .px(px(14.0))
                                .py(px(6.0))
                                .rounded(px(10.0))
                                .bg(theme.elevated_bg)
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(13.5))
                                .font_weight(FontWeight::BOLD)
                                .text_color(theme.accent)
                                .child(SharedString::from(format!("{}", port_draft))),
                        )
                        .child(
                            div()
                                .id("btn_port_inc")
                                .px(px(11.0))
                                .py(px(6.0))
                                .rounded(px(10.0))
                                .cursor_pointer()
                                .bg(theme.elevated_bg)
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(13.0))
                                .font_weight(FontWeight::BOLD)
                                .text_color(theme.text_primary)
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.port_draft = this.port_draft.saturating_add(1);
                                    cx.notify();
                                }))
                                .child("+"),
                        )
                        .child(
                            div()
                                .id("btn_port_apply")
                                .px(px(14.0))
                                .py(px(6.0))
                                .rounded(px(99.0))
                                .cursor_pointer()
                                .bg(theme.primary_btn_bg)
                                .text_size(px(12.5))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.primary_btn_fg)
                                .on_click(cx.listener(|this, _, _, cx| {
                                    let p = this.port_draft;
                                    this.dispatch(BackendCommand::SavePort(p), cx);
                                }))
                                .child(if is_vi { "Áp dụng" } else { "Apply" }),
                        ),
                ),
        )
        .child(
            div()
                .flex()
                .items_center()
                .gap(px(8.0))
                .children([8765u16, 8766u16, 8888u16, 9000u16].into_iter().map(|preset| {
                    let is_cur = port_draft == preset;
                    let pid = SharedString::from(format!("port_preset_{}", preset));
                    div()
                        .id(pid)
                        .px(px(11.0))
                        .py(px(4.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(if is_cur {
                            theme.accent_soft
                        } else {
                            theme.elevated_bg
                        })
                        .border_1()
                        .border_color(theme.border)
                        .text_size(px(11.5))
                        .font_weight(FontWeight::MEDIUM)
                        .text_color(if is_cur {
                            theme.accent
                        } else {
                            theme.text_secondary
                        })
                        .on_click(cx.listener(move |this, _, _, cx| {
                            this.port_draft = preset;
                            cx.notify();
                        }))
                        .child(SharedString::from(format!("Preset {}", preset)))
                })),
        );

    // 2. Security & Tailscale Serve Card
    let security_card = div()
        .flex()
        .flex_col()
        .gap(px(10.0))
        .p(px(18.0))
        .rounded(px(18.0))
        .bg(theme.card_bg)
        .border_1()
        .border_color(theme.border)
        .child(
            div()
                .text_size(px(15.0))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(theme.text_primary)
                .child(if is_vi {
                    "Bảo mật từ xa & Tailscale Serve"
                } else {
                    "Remote Security & Tailscale Serve"
                }),
        )
        .child(toggle_pill(
            TogglePillSpec {
                id: "tgl_remote_paused",
                label: if is_vi { "Tạm dừng kết nối từ xa" } else { "Pause Remote Access" },
                desc: if is_vi {
                    "Chặn tức thì mọi kết nối ngoài LAN/Iroh mà không tắt PC Agent"
                } else {
                    "Temporarily block incoming remote connections while keeping Agent alive"
                },
                active: paused,
                on_label: if is_vi { "Đang tạm dừng" } else { "Paused" },
                off_label: if is_vi { "Đang mở" } else { "Active" },
            },
            theme,
            move |this, cx| this.dispatch(BackendCommand::ToggleRemotePaused(!paused), cx),
            cx,
        ))
        .child(toggle_pill(
            TogglePillSpec {
                id: "tgl_allow_lan",
                label: if is_vi { "Cho phép kết nối LAN Wi-Fi" } else { "Allow LAN Wi-Fi Access" },
                desc: if is_vi {
                    "Cho phép điện thoại ghép đôi qua IP cục bộ trong cùng mạng Wi-Fi"
                } else {
                    "Allow paired mobile clients to connect over local Wi-Fi"
                },
                active: allow_lan,
                on_label: if is_vi { "Đang bật" } else { "Enabled" },
                off_label: if is_vi { "Đã tắt" } else { "Disabled" },
            },
            theme,
            move |this, cx| this.dispatch(BackendCommand::ToggleAllowLan(!allow_lan), cx),
            cx,
        ))
        .child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(12.0))
                .p(px(12.0))
                .rounded(px(14.0))
                .bg(theme.elevated_bg)
                .border_1()
                .border_color(theme.border)
                .child(
                    div()
                        .flex_1()
                        .flex()
                        .flex_col()
                        .gap(px(2.0))
                        .child(
                            div()
                                .text_size(px(13.0))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.text_primary)
                                .child("Tailscale Serve HTTPS (iPhone / Web PWA)"),
                        )
                        .child(
                            div()
                                .text_size(px(11.5))
                                .text_color(if ts_active {
                                    theme.ok
                                } else {
                                    theme.text_secondary
                                })
                                .child(SharedString::from(if ts_active {
                                    ts_serve
                                        .as_ref()
                                        .and_then(|t| t.https_url.clone())
                                        .unwrap_or_else(|| "HTTPS Active".to_string())
                                } else if !ts_installed {
                                    if is_vi {
                                        "Chưa cài Tailscale trên máy PC này"
                                    } else {
                                        "Tailscale is not installed"
                                    }
                                    .to_string()
                                } else if is_vi {
                                    "Bật để cấp mã QR Magic-Link HTTPS cho trình duyệt/iPhone"
                                        .to_string()
                                } else {
                                    "Enable to expose HTTPS QR Magic-Link for iPhone/PWA"
                                        .to_string()
                                })),
                        ),
                )
                .child(
                    div()
                        .id("btn_toggle_ts_serve")
                        .px(px(12.0))
                        .py(px(6.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(if ts_active {
                            theme.danger_soft
                        } else {
                            theme.primary_btn_bg
                        })
                        .text_size(px(12.0))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(if ts_active {
                            theme.danger
                        } else {
                            theme.primary_btn_fg
                        })
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if ts_active {
                                this.dispatch(BackendCommand::DisableTailscaleServe, cx);
                            } else {
                                this.dispatch(BackendCommand::EnableTailscaleServe, cx);
                            }
                        }))
                        .child(if ts_active {
                            if is_vi { "Tắt Serve" } else { "Disable Serve" }
                        } else if is_vi {
                            "Bật Serve HTTPS"
                        } else {
                            "Enable Serve HTTPS"
                        }),
                ),
        )
        .child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(12.0))
                .p(px(12.0))
                .rounded(px(14.0))
                .bg(theme.elevated_bg)
                .border_1()
                .border_color(theme.border)
                .child(
                    div()
                        .flex_1()
                        .flex()
                        .flex_col()
                        .gap(px(2.0))
                        .child(
                            div()
                                .text_size(px(13.0))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.text_primary)
                                .child(if is_vi {
                                    "Thu hồi thiết bị đã ghép đôi"
                                } else {
                                    "Revoke Paired Devices"
                                }),
                        )
                        .child(
                            div()
                                .text_size(px(11.5))
                                .text_color(theme.text_secondary)
                                .child(if is_vi {
                                    "Thu hồi toàn bộ token của mọi điện thoại/PWA đã ghép đôi trước đó"
                                } else {
                                    "Revoke all previously paired mobile & PWA access tokens"
                                }),
                        ),
                )
                .child(
                    div()
                        .id("btn_revoke_all")
                        .px(px(12.0))
                        .py(px(6.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(theme.danger_soft)
                        .text_size(px(12.0))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(theme.danger)
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.dispatch(BackendCommand::RevokeAllDevices, cx);
                        }))
                        .child(if is_vi {
                            "Thu hồi tất cả"
                        } else {
                            "Revoke All"
                        }),
                ),
        );

    // 3. System Behavior Card
    let system_card = div()
        .flex()
        .flex_col()
        .gap(px(10.0))
        .p(px(18.0))
        .rounded(px(18.0))
        .bg(theme.card_bg)
        .border_1()
        .border_color(theme.border)
        .child(
            div()
                .text_size(px(15.0))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(theme.text_primary)
                .child(if is_vi {
                    "Hệ thống, Gaming Mode & Giao diện"
                } else {
                    "System, Gaming Mode & Appearance"
                }),
        )
        .child(toggle_pill(
            TogglePillSpec {
                id: "tgl_autostart",
                label: if is_vi { "Tự khởi động cùng Windows" } else { "Start with Windows" },
                desc: if is_vi {
                    "Đăng ký Task Scheduler chạy nền không cửa sổ console khi đăng nhập"
                } else {
                    "Register hidden background Task Scheduler agent on logon"
                },
                active: auto_start,
                on_label: if is_vi { "Bật" } else { "On" },
                off_label: if is_vi { "Tắt" } else { "Off" },
            },
            theme,
            move |this, cx| this.dispatch(BackendCommand::ToggleAutoStart(!auto_start), cx),
            cx,
        ))
        .child(toggle_pill(
            TogglePillSpec {
                id: "tgl_keep_awake",
                label: if is_vi { "Chống ngủ máy (Focus / Keep Awake)" } else { "Prevent PC Sleep (Keep Awake)" },
                desc: if is_vi {
                    "Giữ phiên Iroh/LAN thông suốt bằng PowerCreateRequest (không dùng SC_MONITORPOWER)"
                } else {
                    "Uses PowerCreateRequest to stay online without forcing monitor sleep"
                },
                active: keep_awake,
                on_label: if is_vi { "Bật" } else { "On" },
                off_label: if is_vi { "Tắt" } else { "Off" },
            },
            theme,
            move |this, cx| this.dispatch(BackendCommand::ToggleKeepAwake(!keep_awake), cx),
            cx,
        ))
        .child(toggle_pill(
            TogglePillSpec {
                id: "tgl_gaming_auto",
                label: if is_vi { "Tự động Zero-Lag Gaming Mode" } else { "Auto Zero-Lag Gaming Mode" },
                desc: if is_vi {
                    "Giảm tối đa chu kỳ quét nền khi phát hiện game fullscreen"
                } else {
                    "Throttle background polling when fullscreen games run"
                },
                active: gaming_auto,
                on_label: if is_vi { "Bật" } else { "On" },
                off_label: if is_vi { "Tắt" } else { "Off" },
            },
            theme,
            move |this, cx| this.dispatch(BackendCommand::ToggleGamingAuto(!gaming_auto), cx),
            cx,
        ))
        .child(toggle_pill(
            TogglePillSpec {
                id: "tgl_gaming_manual",
                label: if is_vi { "Ép bật Gaming Mode thủ công" } else { "Manual Gaming Mode" },
                desc: if is_vi {
                    "Duy trì ưu tiên FPS/RAM ở mức tối đa ngay cả ngoài game"
                } else {
                    "Keep maximum FPS/RAM headroom continuously"
                },
                active: gaming_manual,
                on_label: if is_vi { "Bật" } else { "On" },
                off_label: if is_vi { "Tắt" } else { "Off" },
            },
            theme,
            move |this, cx| this.dispatch(BackendCommand::ToggleGamingManual(!gaming_manual), cx),
            cx,
        ));

    div()
        .flex()
        .flex_col()
        .gap(px(14.0))
        .child(port_card)
        .child(security_card)
        .child(system_card)
}

pub fn render_diagnostics_view(
    app: &GravitySetupApp,
    theme: GpuiTheme,
    cx: &mut Context<GravitySetupApp>,
) -> impl IntoElement {
    let is_vi = app.is_vi();
    let snap = app.snapshot.as_ref();
    let version = snap
        .map(|s| s.app_version.clone())
        .unwrap_or_else(|| gravity_remote_core::APP_VERSION.to_string());
    let releases_url = snap
        .map(|s| s.releases_page_url.clone())
        .unwrap_or_else(|| "https://github.com".to_string());

    // 1. GitHub Host Update Card
    let update_card = {
        let mut card = div()
            .flex()
            .flex_col()
            .gap(px(10.0))
            .p(px(18.0))
            .rounded(px(18.0))
            .bg(theme.card_bg)
            .border_1()
            .border_color(theme.border)
            .child(
                div()
                    .flex()
                    .items_center()
                    .justify_between()
                    .child(
                        div()
                            .flex()
                            .flex_col()
                            .gap(px(2.0))
                            .child(
                                div()
                                    .text_size(px(15.0))
                                    .font_weight(FontWeight::SEMIBOLD)
                                    .text_color(theme.text_primary)
                                    .child(if is_vi {
                                        "Cập nhật Host PC (Portable ZIP)"
                                    } else {
                                        "PC Host Updates (Portable ZIP)"
                                    }),
                            )
                            .child(
                                div()
                                    .text_size(px(12.0))
                                    .text_color(theme.text_secondary)
                                    .child(SharedString::from(format!(
                                        "{}: v{}",
                                        if is_vi { "Phiên bản hiện tại" } else { "Current version" },
                                        version
                                    ))),
                            ),
                    )
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(8.0))
                            .child(
                                div()
                                    .id("btn_check_update")
                                    .px(px(13.0))
                                    .py(px(7.0))
                                    .rounded(px(99.0))
                                    .cursor_pointer()
                                    .bg(theme.primary_btn_bg)
                                    .text_size(px(12.0))
                                    .font_weight(FontWeight::SEMIBOLD)
                                    .text_color(theme.primary_btn_fg)
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.dispatch(BackendCommand::CheckUpdate, cx);
                                    }))
                                    .child(if is_vi {
                                        "Kiểm tra cập nhật"
                                    } else {
                                        "Check Updates"
                                    }),
                            )
                            .child({
                                let rel_url = releases_url.clone();
                                div()
                                    .id("btn_open_releases")
                                    .px(px(12.0))
                                    .py(px(7.0))
                                    .rounded(px(99.0))
                                    .cursor_pointer()
                                    .bg(theme.elevated_bg)
                                    .border_1()
                                    .border_color(theme.border)
                                    .text_size(px(12.0))
                                    .text_color(theme.text_primary)
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        this.dispatch(
                                            BackendCommand::OpenReleaseUrl(rel_url.clone()),
                                            cx,
                                        );
                                    }))
                                    .child("GitHub Releases")
                            }),
                    ),
            );

        match &app.update_state {
            UpdateBannerState::Idle => {}
            UpdateBannerState::Checking(msg)
            | UpdateBannerState::Downloading(msg)
            | UpdateBannerState::Installing(msg) => {
                card = card.child(
                    div()
                        .p(px(10.0))
                        .rounded(px(12.0))
                        .bg(theme.accent_soft)
                        .text_size(px(12.0))
                        .text_color(theme.accent)
                        .child(SharedString::from(msg.clone())),
                );
            }
            UpdateBannerState::Error(err) => {
                card = card.child(
                    div()
                        .p(px(10.0))
                        .rounded(px(12.0))
                        .bg(theme.danger_soft)
                        .text_size(px(12.0))
                        .text_color(theme.danger)
                        .child(SharedString::from(err.clone())),
                );
            }
            UpdateBannerState::Checked(info) => {
                card = card.child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .gap(px(10.0))
                        .p(px(10.0))
                        .rounded(px(12.0))
                        .bg(if info.update_available {
                            theme.warn_soft
                        } else {
                            theme.ok_soft
                        })
                        .child(
                            div()
                                .flex_1()
                                .text_size(px(12.0))
                                .text_color(if info.update_available {
                                    theme.warn
                                } else {
                                    theme.ok
                                })
                                .child(SharedString::from(info.message.clone())),
                        )
                        .when(info.update_available, |row| {
                            row.child(
                                div()
                                    .id("btn_apply_update")
                                    .px(px(12.0))
                                    .py(px(6.0))
                                    .rounded(px(99.0))
                                    .cursor_pointer()
                                    .bg(theme.primary_btn_bg)
                                    .text_size(px(12.0))
                                    .font_weight(FontWeight::SEMIBOLD)
                                    .text_color(theme.primary_btn_fg)
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.dispatch(BackendCommand::ApplyUpdate, cx);
                                    }))
                                    .child(if is_vi {
                                        "Tải & Nâng cấp"
                                    } else {
                                        "Download & Install"
                                    }),
                            )
                        }),
                );
            }
        }
        card
    };

    // 2. Preflight Checks & Self-Tests
    let checks = snap.map(|s| s.checks.clone()).unwrap_or_default();
    let tests = snap.map(|s| s.tests.clone()).unwrap_or_default();

    let diag_card = div()
        .flex()
        .flex_col()
        .gap(px(10.0))
        .p(px(18.0))
        .rounded(px(18.0))
        .bg(theme.card_bg)
        .border_1()
        .border_color(theme.border)
        .child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .child(
                    div()
                        .text_size(px(15.0))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(theme.text_primary)
                        .child(if is_vi {
                            "Chẩn đoán & Tự kiểm thử Edge Cases"
                        } else {
                            "Preflight Diagnostics & Self-Tests"
                        }),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.0))
                        .child(
                            div()
                                .id("btn_run_checks")
                                .px(px(12.0))
                                .py(px(6.0))
                                .rounded(px(99.0))
                                .cursor_pointer()
                                .bg(theme.elevated_bg)
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(12.0))
                                .text_color(theme.text_primary)
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.dispatch(BackendCommand::RunChecks, cx);
                                }))
                                .child(if is_vi { "Quét hệ thống" } else { "Run Preflight" }),
                        )
                        .child(
                            div()
                                .id("btn_run_tests")
                                .px(px(12.0))
                                .py(px(6.0))
                                .rounded(px(99.0))
                                .cursor_pointer()
                                .bg(theme.elevated_bg)
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(12.0))
                                .text_color(theme.accent)
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.dispatch(BackendCommand::RunTests, cx);
                                }))
                                .child(if is_vi { "Chạy Self-Tests" } else { "Run Self-Tests" }),
                        )
                        .child(
                            div()
                                .id("btn_export_report")
                                .px(px(12.0))
                                .py(px(6.0))
                                .rounded(px(99.0))
                                .cursor_pointer()
                                .bg(theme.elevated_bg)
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(12.0))
                                .text_color(theme.text_secondary)
                                .on_click(cx.listener(|this, _, _, cx| {
                                    this.dispatch(BackendCommand::ExportReport, cx);
                                }))
                                .child(if is_vi { "Xuất JSON" } else { "Export JSON" }),
                        ),
                ),
        )
        .children(checks.into_iter().chain(tests).map(|item| {
            let (badge_bg, badge_fg, label) = match item.status {
                CheckStatus::Pass => (theme.ok_soft, theme.ok, "PASS"),
                CheckStatus::Warn => (theme.warn_soft, theme.warn, "WARN"),
                CheckStatus::Fail => (theme.danger_soft, theme.danger, "FAIL"),
                CheckStatus::Skip => (theme.elevated_bg, theme.text_muted, "SKIP"),
            };
            div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(8.0))
                .p(px(10.0))
                .rounded(px(12.0))
                .bg(theme.elevated_bg)
                .child(
                    div()
                        .flex_1()
                        .flex()
                        .flex_col()
                        .gap(px(2.0))
                        .child(
                            div()
                                .text_size(px(12.5))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.text_primary)
                                .child(SharedString::from(item.name)),
                        )
                        .child(
                            div()
                                .text_size(px(11.0))
                                .text_color(theme.text_secondary)
                                .child(SharedString::from(item.detail)),
                        ),
                )
                .child(
                    div()
                        .px(px(8.0))
                        .py(px(2.0))
                        .rounded(px(99.0))
                        .bg(badge_bg)
                        .text_size(px(10.5))
                        .font_weight(FontWeight::BOLD)
                        .text_color(badge_fg)
                        .child(label),
                )
        }));

    // 3. Uninstall Card (2-step safe confirmation)
    let confirm_uninstall = app.confirm_uninstall;
    let danger_card = div()
        .flex()
        .items_center()
        .justify_between()
        .gap(px(12.0))
        .p(px(18.0))
        .rounded(px(18.0))
        .bg(theme.card_bg)
        .border_1()
        .border_color(theme.border)
        .child(
            div()
                .flex()
                .flex_col()
                .gap(px(2.0))
                .child(
                    div()
                        .text_size(px(14.0))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(theme.danger)
                        .child(if is_vi {
                            "Gỡ cài đặt dịch vụ nền & tường lửa"
                        } else {
                            "Uninstall Service & Firewall Rules"
                        }),
                )
                .child(
                    div()
                        .text_size(px(11.5))
                        .text_color(theme.text_secondary)
                        .child(if is_vi {
                            "Dừng Task Scheduler & xóa rule tường lửa Gravity Remote"
                        } else {
                            "Stops background Task Scheduler & cleans firewall rules"
                        }),
                ),
        )
        .child(if confirm_uninstall {
            div()
                .flex()
                .items_center()
                .gap(px(8.0))
                .child(
                    div()
                        .id("btn_uninstall_cancel")
                        .px(px(12.0))
                        .py(px(6.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(theme.elevated_bg)
                        .text_size(px(12.0))
                        .text_color(theme.text_primary)
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.confirm_uninstall = false;
                            cx.notify();
                        }))
                        .child(if is_vi { "Hủy" } else { "Cancel" }),
                )
                .child(
                    div()
                        .id("btn_uninstall_confirm")
                        .px(px(12.0))
                        .py(px(6.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(theme.danger)
                        .text_size(px(12.0))
                        .font_weight(FontWeight::BOLD)
                        .text_color(theme.bg_canvas)
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.confirm_uninstall = false;
                            this.dispatch(BackendCommand::Uninstall, cx);
                        }))
                        .child(if is_vi { "Xác nhận gỡ" } else { "Confirm Uninstall" }),
                )
                .into_any_element()
        } else {
            div()
                .id("btn_uninstall_arm")
                .px(px(13.0))
                .py(px(6.0))
                .rounded(px(99.0))
                .cursor_pointer()
                .bg(theme.danger_soft)
                .text_size(px(12.0))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(theme.danger)
                .on_click(cx.listener(|this, _, _, cx| {
                    this.confirm_uninstall = true;
                    cx.notify();
                }))
                .child(if is_vi { "Gỡ cài đặt" } else { "Uninstall" })
                .into_any_element()
        });

    div()
        .flex()
        .flex_col()
        .gap(px(14.0))
        .child(update_card)
        .child(diag_card)
        .child(danger_card)
}
