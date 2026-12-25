use gpui::{div, prelude::*, px, Context, FontWeight, IntoElement, SharedString};

use gravity_remote_core::providers::ProviderAuthState;

use super::app_state::{BackendCommand, SetupSnapshot};
use super::qr_view::render_qr_card;
use super::theme::GpuiTheme;
use super::GravitySetupApp;

pub fn render_overview_view(
    app: &GravitySetupApp,
    theme: GpuiTheme,
    cx: &mut Context<GravitySetupApp>,
) -> impl IntoElement {
    let snap = app.snapshot.as_ref();
    let is_vi = app.is_vi();
    let agent_running = snap.map(|s| s.readiness.agent_running).unwrap_or(false);
    let port = snap.map(|s| s.config.port).unwrap_or(8765);
    let busy = app.busy_action.is_some();

    let hero_card = div()
        .flex()
        .items_center()
        .justify_between()
        .gap(px(14.0))
        .p(px(18.0))
        .rounded(px(18.0))
        .bg(theme.card_bg)
        .border_1()
        .border_color(theme.border)
        .child(
            div()
                .flex()
                .flex_col()
                .gap(px(4.0))
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(8.0))
                        .child(
                            div()
                                .text_size(px(17.0))
                                .font_weight(FontWeight::BOLD)
                                .text_color(theme.text_primary)
                                .child(if is_vi {
                                    "Máy chủ PC & Bảng điều khiển"
                                } else {
                                    "PC Host & Control Center"
                                }),
                        )
                        .child(
                            div()
                                .px(px(9.0))
                                .py(px(3.0))
                                .rounded(px(99.0))
                                .bg(if agent_running {
                                    theme.ok_soft
                                } else {
                                    theme.warn_soft
                                })
                                .text_size(px(11.0))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(if agent_running {
                                    theme.ok
                                } else {
                                    theme.warn
                                })
                                .child(if agent_running {
                                    if is_vi {
                                        "Agent đang chạy"
                                    } else {
                                        "Agent online"
                                    }
                                } else if is_vi {
                                    "Agent đang tắt"
                                } else {
                                    "Agent stopped"
                                }),
                        ),
                )
                .child(
                    div()
                        .text_size(px(12.5))
                        .text_color(theme.text_secondary)
                        .child(SharedString::from(if is_vi {
                            if agent_running {
                                "Sẵn sàng kết nối điện thoại của bạn bằng mã QR bên dưới".to_string()
                            } else {
                                "Bấm 'Thiết lập 1 chạm' để tự cài đặt và bật kết nối ngay".to_string()
                            }
                        } else if agent_running {
                            format!("Ready to pair your phone with the QR code below (port {})", port)
                        } else {
                            "Click 'One-Click Setup' to configure and start automatically".to_string()
                        })),
                ),
        )
        .child(
            div()
                .flex()
                .items_center()
                .gap(px(8.0))
                .child(
                    div()
                        .id("btn_one_click_setup")
                        .px(px(14.0))
                        .py(px(8.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(if busy { theme.elevated_bg } else { theme.primary_btn_bg })
                        .text_size(px(12.5))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(if busy { theme.text_secondary } else { theme.primary_btn_fg })
                        .on_click(cx.listener(move |this, _, _, cx| {
                            if !busy {
                                this.dispatch(BackendCommand::OneClickSetup, cx);
                            }
                        }))
                        .child(if busy {
                            if is_vi {
                                "Đang thiết lập..."
                            } else {
                                "Setting up..."
                            }
                        } else if is_vi {
                            "Thiết lập 1 chạm"
                        } else {
                            "One-Click Setup"
                        }),
                )
                .child(
                    div()
                        .id("btn_restart_agent")
                        .px(px(13.0))
                        .py(px(8.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(theme.elevated_bg)
                        .border_1()
                        .border_color(theme.border)
                        .text_size(px(12.5))
                        .font_weight(FontWeight::MEDIUM)
                        .text_color(theme.text_primary)
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.dispatch(BackendCommand::RestartAgent, cx);
                        }))
                        .child(if is_vi {
                            "Khởi động lại Agent"
                        } else {
                            "Restart Agent"
                        }),
                )
                .child(
                    div()
                        .id("btn_refresh_overview")
                        .px(px(11.0))
                        .py(px(8.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(theme.elevated_bg)
                        .border_1()
                        .border_color(theme.border)
                        .text_size(px(12.5))
                        .text_color(theme.text_secondary)
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.dispatch(BackendCommand::Refresh, cx);
                        }))
                        .child(if is_vi { "Làm mới" } else { "Refresh" }),
                ),
        );

    let qr_col = div().flex_1().child(render_qr_card(
        snap,
        app.qr_tab,
        is_vi,
        theme,
        cx,
    ));

    let providers_col = div()
        .flex_1()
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
                        .text_size(px(15.0))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(theme.text_primary)
                        .child("3 AI CLI Engines"),
                )
                .child(
                    div()
                        .id("btn_refresh_providers")
                        .px(px(10.0))
                        .py(px(5.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(theme.elevated_bg)
                        .border_1()
                        .border_color(theme.border)
                        .text_size(px(11.5))
                        .font_weight(FontWeight::MEDIUM)
                        .text_color(theme.accent)
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.dispatch(BackendCommand::RefreshProviders, cx);
                        }))
                        .child(if is_vi {
                            "Xác minh & Đồng bộ"
                        } else {
                            "Verify & Sync"
                        }),
                ),
        )
        .children(render_provider_rows(snap, is_vi, theme, cx));

    let bento_row = div()
        .flex()
        .flex_row()
        .gap(px(14.0))
        .items_start()
        .child(qr_col)
        .child(providers_col);

    let logs_tail: Vec<String> = app.logs.iter().rev().take(6).rev().cloned().collect();
    let logs_card = div()
        .flex()
        .flex_col()
        .gap(px(6.0))
        .p(px(16.0))
        .rounded(px(18.0))
        .bg(theme.card_bg)
        .border_1()
        .border_color(theme.border)
        .child(
            div()
                .text_size(px(13.0))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(theme.text_primary)
                .child(if is_vi {
                    "Nhật ký hoạt động gần đây"
                } else {
                    "Recent Activity"
                }),
        )
        .child(if logs_tail.is_empty() {
            div()
                .text_size(px(12.0))
                .text_color(theme.text_muted)
                .child(if is_vi {
                    "Sẵn sàng nhận lệnh từ hệ thống hoặc thiết bị di động."
                } else {
                    "Ready for local or mobile commands."
                })
                .into_any_element()
        } else {
            div()
                .flex()
                .flex_col()
                .gap(px(3.0))
                .children(logs_tail.into_iter().map(|line| {
                    div()
                        .text_size(px(11.5))
                        .text_color(theme.text_secondary)
                        .child(SharedString::from(line))
                }))
                .into_any_element()
        });

    let write_err = snap.and_then(|s| s.portable_write_error.as_ref()).cloned();
    let dpapi_migrated = snap.map(|s| s.dpapi_migrated).unwrap_or(false);
    let needs_migration = snap.map(|s| s.needs_legacy_migration).unwrap_or(false);

    let mut root = div()
        .flex()
        .flex_col()
        .gap(px(14.0));

    if let Some(err) = write_err {
        root = root.child(
            div()
                .flex()
                .flex_col()
                .gap(px(4.0))
                .p(px(14.0))
                .rounded(px(14.0))
                .bg(theme.danger_soft)
                .border_1()
                .border_color(theme.danger)
                .child(
                    div()
                        .text_size(px(13.0))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(theme.danger)
                        .child(if is_vi {
                            "Không thể ghi dữ liệu Portable tại thư mục hiện tại (chỉ đọc)"
                        } else {
                            "Portable data directory is read-only / not writable"
                        }),
                )
                .child(
                    div()
                        .text_size(px(11.5))
                        .text_color(theme.text_secondary)
                        .child(SharedString::from(err)),
                ),
        );
    }

    if dpapi_migrated {
        root = root.child(
            div()
                .p(px(12.0))
                .rounded(px(14.0))
                .bg(theme.warn_soft)
                .border_1()
                .border_color(theme.warn)
                .text_size(px(12.0))
                .text_color(theme.text_primary)
                .child(if is_vi {
                    "Phát hiện thư mục Portable chuyển từ máy/tài khoản Windows khác: token DPAPI cũ đã được lưu trữ dự phòng, vui lòng quét QR v2 để ghép đôi lại thiết bị."
                } else {
                    "Portable folder moved from another Windows user/machine: old DPAPI tokens were archived, please re-pair via QR v2."
                }),
        );
    }

    if needs_migration {
        root = root.child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(10.0))
                .p(px(12.0))
                .rounded(px(14.0))
                .bg(theme.warn_soft)
                .border_1()
                .border_color(theme.warn)
                .child(
                    div()
                        .text_size(px(12.0))
                        .text_color(theme.text_primary)
                        .child(if is_vi {
                            "Tìm thấy cấu hình cũ trong %LOCALAPPDATA%\\GravityRemote. Nhập sang chế độ Portable?"
                        } else {
                            "Found legacy data in %LOCALAPPDATA%\\GravityRemote. Migrate into Portable data/?"
                        }),
                )
                .child(
                    div()
                        .id("btn_migrate_legacy")
                        .px(px(12.0))
                        .py(px(6.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(theme.primary_btn_bg)
                        .text_size(px(11.5))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(theme.primary_btn_fg)
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.dispatch(BackendCommand::MigrateLegacyData, cx);
                        }))
                        .child(if is_vi { "Di chuyển dữ liệu cũ" } else { "Migrate Legacy Data" }),
                ),
        );
    }

    root.child(hero_card)
        .child(bento_row)
        .child(logs_card)
}

fn render_provider_rows(
    snap: Option<&SetupSnapshot>,
    is_vi: bool,
    theme: GpuiTheme,
    cx: &mut Context<GravitySetupApp>,
) -> Vec<impl IntoElement> {
    let Some(s) = snap else {
        return vec![div()
            .text_size(px(12.5))
            .text_color(theme.text_muted)
            .child(if is_vi {
                "Đang dò các AI CLI trên máy..."
            } else {
                "Probing installed AI CLIs..."
            })
            .into_any_element()];
    };

    s.providers
        .iter()
        .map(|prov| {
            let pid = prov.id;
            let enabled = prov.enabled;
            let installed = prov.installed;
            let authed = matches!(prov.auth_state, ProviderAuthState::Authenticated);
            let status_text = if !installed {
                if is_vi {
                    "Chưa cài"
                } else {
                    "Not installed"
                }
                .to_string()
            } else if authed {
                let ver = prov.version.as_deref().unwrap_or("ready");
                format!("OK · {}", ver)
            } else if is_vi {
                "Chưa đăng nhập".to_string()
            } else {
                "Sign-in needed".to_string()
            };

            let toggle_id = SharedString::from(format!("prov_toggle_{}", pid.as_str()));
            let cli_id = SharedString::from(format!("prov_cli_{}", pid.as_str()));
            let action_mode: &'static str = if installed {
                "login"
            } else {
                "install"
            };

            div()
                .flex()
                .flex_col()
                .gap(px(8.0))
                .p(px(12.0))
                .rounded(px(14.0))
                .bg(theme.elevated_bg)
                .border_1()
                .border_color(theme.border)
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .gap(px(8.0))
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(8.0))
                                .child(
                                    div()
                                        .text_size(px(13.5))
                                        .font_weight(FontWeight::SEMIBOLD)
                                        .text_color(theme.text_primary)
                                        .child(SharedString::from(prov.display_name.clone())),
                                )
                                .child(
                                    div()
                                        .px(px(7.0))
                                        .py(px(2.0))
                                        .rounded(px(99.0))
                                        .bg(if installed && authed {
                                            theme.ok_soft
                                        } else if installed {
                                            theme.warn_soft
                                        } else {
                                            theme.danger_soft
                                        })
                                        .text_size(px(11.0))
                                        .font_weight(FontWeight::MEDIUM)
                                        .text_color(if installed && authed {
                                            theme.ok
                                        } else if installed {
                                            theme.warn
                                        } else {
                                            theme.danger
                                        })
                                        .child(SharedString::from(status_text)),
                                ),
                        )
                        .child(
                            div()
                                .id(toggle_id)
                                .px(px(10.0))
                                .py(px(4.0))
                                .rounded(px(99.0))
                                .cursor_pointer()
                                .bg(if enabled {
                                    theme.accent_soft
                                } else {
                                    theme.card_bg
                                })
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(11.5))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(if enabled {
                                    theme.accent
                                } else {
                                    theme.text_muted
                                })
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.dispatch(BackendCommand::ToggleProvider(pid, !enabled), cx);
                                }))
                                .child(if enabled {
                                    if is_vi { "Đang bật" } else { "Enabled" }
                                } else if is_vi {
                                    "Đang tắt"
                                } else {
                                    "Disabled"
                                }),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .gap(px(8.0))
                        .child(
                            div()
                                .flex_1()
                                .text_size(px(11.5))
                                .text_color(theme.text_secondary)
                                .child(SharedString::from(if !prov.auth_detail.is_empty() {
                                    prov.auth_detail.clone()
                                } else if let Some(ref exe) = prov.executable {
                                    exe.clone()
                                } else {
                                    if is_vi {
                                        "Bấm Terminal hướng dẫn để cài hoặc đăng nhập CLI."
                                    } else {
                                        "Open Guided Terminal to install or sign in."
                                    }
                                    .to_string()
                                })),
                        )
                        .child(
                            div()
                                .id(cli_id)
                                .px(px(10.0))
                                .py(px(4.0))
                                .rounded(px(10.0))
                                .cursor_pointer()
                                .bg(theme.card_bg)
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(11.5))
                                .font_weight(FontWeight::MEDIUM)
                                .text_color(theme.text_primary)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.dispatch(
                                        BackendCommand::GuidedCliTerminal(pid, action_mode),
                                        cx,
                                    );
                                }))
                                .child(if installed && !authed {
                                    if is_vi { "Đăng nhập CLI" } else { "CLI Sign-in" }
                                } else if !installed {
                                    if is_vi { "Cài đặt CLI" } else { "Install CLI" }
                                } else if is_vi {
                                    "Mở Terminal CLI"
                                } else {
                                    "Open CLI"
                                }),
                        ),
                )
                .into_any_element()
        })
        .collect()
}
