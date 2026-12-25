use gpui::{
    bounds, canvas, div, fill, point, prelude::*, px, rgb, size, Context, FontWeight,
    IntoElement, SharedString,
};

use super::app_state::{BackendCommand, QrData, QrTab, SetupSnapshot};
use super::theme::GpuiTheme;
use super::GravitySetupApp;

pub fn render_qr_card(
    snap: Option<&SetupSnapshot>,
    active_qr_tab: QrTab,
    is_vi: bool,
    theme: GpuiTheme,
    cx: &mut Context<GravitySetupApp>,
) -> impl IntoElement {
    let lan_qr = snap.and_then(|s| s.qr_lan.as_ref());
    let ts_qr = snap.and_then(|s| s.qr_tailscale.as_ref());
    let pwa_qr = snap.and_then(|s| s.qr_pwa.as_ref());

    let selected_qr: Option<&QrData> = match active_qr_tab {
        QrTab::Lan => lan_qr,
        QrTab::Tailscale => ts_qr,
        QrTab::PwaHttps => pwa_qr,
    };

    let tab_btn = |id: &'static str, label: &'static str, tab: QrTab, available: bool| {
        let selected = active_qr_tab == tab;
        div()
            .id(id)
            .px(px(12.0))
            .py(px(6.0))
            .rounded(px(99.0))
            .cursor_pointer()
            .bg(if selected {
                theme.primary_btn_bg
            } else {
                theme.elevated_bg
            })
            .border_1()
            .border_color(if selected {
                theme.primary_btn_bg
            } else {
                theme.border
            })
            .text_size(px(12.0))
            .font_weight(FontWeight::SEMIBOLD)
            .text_color(if !available && !selected {
                theme.text_muted
            } else if selected {
                theme.primary_btn_fg
            } else {
                theme.text_primary
            })
            .on_click(cx.listener(move |this, _, _, cx| {
                this.qr_tab = tab;
                let cmd = match tab {
                    QrTab::PwaHttps => BackendCommand::StartPwaMagicLink,
                    _ => BackendCommand::StartAndroidPairV2(tab),
                };
                this.dispatch(cmd, cx);
            }))
            .child(label)
    };

    let win_open = snap.map(|s| s.pair_window_open).unwrap_or(false);
    let rem_secs = snap.map(|s| s.pair_expires_in_seconds).unwrap_or(0);
    let pending = snap.map(|s| s.pending_challenges.as_slice()).unwrap_or(&[]);

    let mut card = div()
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
                .gap(px(8.0))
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
                                    "Kết nối điện thoại"
                                } else {
                                    "Pair Your Phone"
                                }),
                        )
                        .child(
                            div()
                                .text_size(px(12.0))
                                .text_color(theme.text_secondary)
                                .child(if is_vi {
                                    "Quét mã bằng app trên điện thoại rồi xác nhận mã 6 ký tự trên máy tính"
                                } else {
                                    "Scan with the phone app, then confirm the 6-character code on PC"
                                }),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(6.0))
                        .when(win_open && rem_secs > 0, |d| {
                            d.child(
                                div()
                                    .px(px(8.0))
                                    .py(px(4.0))
                                    .rounded(px(99.0))
                                    .bg(theme.ok_soft)
                                    .text_size(px(11.0))
                                    .font_weight(FontWeight::SEMIBOLD)
                                    .text_color(theme.ok)
                                    .child(SharedString::from(format!("{}s", rem_secs))),
                            )
                        })
                        .child(
                            div()
                                .id("btn_refresh_qr_v2")
                                .px(px(10.0))
                                .py(px(5.0))
                                .rounded(px(99.0))
                                .cursor_pointer()
                                .bg(theme.elevated_bg)
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(11.5))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.accent)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    let cmd = match this.qr_tab {
                                        QrTab::PwaHttps => BackendCommand::StartPwaMagicLink,
                                        t => BackendCommand::StartAndroidPairV2(t),
                                    };
                                    this.dispatch(cmd, cx);
                                }))
                                .child(if is_vi { "Tạo mã mới" } else { "New QR" }),
                        ),
                ),
        )
        .child(
            div()
                .flex()
                .items_center()
                .gap(px(8.0))
                .child(tab_btn("qr_tab_lan", "LAN Wi-Fi", QrTab::Lan, lan_qr.is_some()))
                .child(tab_btn(
                    "qr_tab_ts",
                    "Tailscale",
                    QrTab::Tailscale,
                    ts_qr.is_some(),
                ))
                .child(tab_btn(
                    "qr_tab_pwa",
                    "PWA HTTPS",
                    QrTab::PwaHttps,
                    pwa_qr.is_some(),
                )),
        )
        .child(if let Some(qr) = selected_qr {
            let qr_size = qr.size.max(1);
            let modules = qr.modules.clone();
            div()
                .flex()
                .flex_col()
                .items_center()
                .gap(px(10.0))
                .child(
                    div()
                        .p(px(14.0))
                        .rounded(px(16.0))
                        .bg(rgb(0xFFFFFF))
                        .child(
                            canvas(
                                |_, _, _| {},
                                move |bounds_rect, _, window, _| {
                                    let side = bounds_rect
                                        .size
                                        .width
                                        .min(bounds_rect.size.height);
                                    let cell = side / (qr_size as f32);
                                    let origin_x = bounds_rect.origin.x
                                        + (bounds_rect.size.width - side) / 2.0;
                                    let origin_y = bounds_rect.origin.y
                                        + (bounds_rect.size.height - side) / 2.0;
                                    let dark = rgb(0x0B0B0D);
                                    for r in 0..qr_size {
                                        for c in 0..qr_size {
                                            if modules.get(r * qr_size + c).copied().unwrap_or(false) {
                                                let qx = origin_x + cell * (c as f32);
                                                let qy = origin_y + cell * (r as f32);
                                                let rect = bounds(
                                                    point(qx, qy),
                                                    size(cell + px(0.45), cell + px(0.45)),
                                                );
                                                window.paint_quad(fill(rect, dark));
                                            }
                                        }
                                    }
                                },
                            )
                            .w(px(196.0))
                            .h(px(196.0)),
                        ),
                )
                .child(
                    div()
                        .px(px(12.0))
                        .py(px(6.0))
                        .rounded(px(10.0))
                        .bg(theme.elevated_bg)
                        .border_1()
                        .border_color(theme.border)
                        .text_size(px(12.0))
                        .font_weight(FontWeight::MEDIUM)
                        .text_color(theme.accent)
                        .child(SharedString::from(qr.url_label.clone())),
                )
                .into_any_element()
        } else {
            let agent_online = snap.map(|s| s.readiness.agent_running).unwrap_or(false);
            let empty_msg = if !agent_online {
                if is_vi {
                    "Agent chưa chạy — bấm 'Thiết lập 1 chạm' hoặc 'Khởi động lại Agent' rồi bấm 'Tạo mã mới'."
                } else {
                    "Agent is stopped — click 'One-Click Setup' or 'Restart Agent', then 'New QR'."
                }
            } else {
                match active_qr_tab {
                    QrTab::Lan => {
                        if is_vi {
                            "Bấm 'Tạo mã mới' để mở cửa sổ QR v2 120 giây (LAN + Iroh P2P)."
                        } else {
                            "Click 'New QR' to open a 120s QR v2 window (LAN + Iroh P2P)."
                        }
                    }
                    QrTab::Tailscale => {
                        if is_vi {
                            "Bấm 'Tạo mã mới' để tạo QR v2 Tailscale (cần bật Tailscale trên PC)."
                        } else {
                            "Click 'New QR' to generate Tailscale QR v2 (requires Tailscale on PC)."
                        }
                    }
                    QrTab::PwaHttps => {
                        if is_vi {
                            "Bấm 'Tạo mã mới' để tạo QR Magic-Link mở trực tiếp trên trình duyệt iPhone/Desktop."
                        } else {
                            "Click 'New QR' to generate a single-use PWA Magic-Link QR for mobile/desktop browsers."
                        }
                    }
                }
            };
            div()
                .h(px(210.0))
                .w_full()
                .flex()
                .items_center()
                .justify_center()
                .p(px(18.0))
                .rounded(px(14.0))
                .bg(theme.elevated_bg)
                .text_size(px(12.5))
                .text_color(theme.text_muted)
                .child(empty_msg)
                .into_any_element()
        });

    for (idx, ch) in pending.iter().enumerate() {
        let cid_accept = ch.challenge_id.clone();
        let cid_reject = ch.challenge_id.clone();
        let sas_label = ch.sas.clone();
        let dev_label = format!("{} ({})", ch.device_name, ch.client_ip);
        card = card.child(
            div()
                .flex()
                .items_center()
                .justify_between()
                .gap(px(10.0))
                .p(px(12.0))
                .rounded(px(12.0))
                .bg(theme.warn_soft)
                .border_1()
                .border_color(theme.warn)
                .child(
                    div()
                        .flex()
                        .flex_col()
                        .gap(px(2.0))
                        .child(
                            div()
                                .text_size(px(12.0))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.warn)
                                .child(if is_vi {
                                    "Xác nhận mã SAS để cấp quyền:"
                                } else {
                                    "Verify SAS code to approve:"
                                }),
                        )
                        .child(
                            div()
                                .text_size(px(18.0))
                                .font_weight(FontWeight::BOLD)
                                .text_color(theme.text_primary)
                                .child(SharedString::from(sas_label)),
                        )
                        .child(
                            div()
                                .text_size(px(11.0))
                                .text_color(theme.text_secondary)
                                .child(SharedString::from(dev_label)),
                        ),
                )
                .child(
                    div()
                        .flex()
                        .items_center()
                        .gap(px(6.0))
                        .child(
                            div()
                                .id(("btn_sas_accept", idx))
                                .px(px(12.0))
                                .py(px(7.0))
                                .rounded(px(99.0))
                                .cursor_pointer()
                                .bg(theme.primary_btn_bg)
                                .text_size(px(12.0))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.primary_btn_fg)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.dispatch(BackendCommand::ConfirmPairChallenge(cid_accept.clone()), cx);
                                }))
                                .child(if is_vi { "Chấp nhận" } else { "Accept" }),
                        )
                        .child(
                            div()
                                .id(("btn_sas_reject", idx))
                                .px(px(10.0))
                                .py(px(7.0))
                                .rounded(px(99.0))
                                .cursor_pointer()
                                .bg(theme.elevated_bg)
                                .border_1()
                                .border_color(theme.border)
                                .text_size(px(12.0))
                                .text_color(theme.danger)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.dispatch(BackendCommand::RejectPairChallenge(cid_reject.clone()), cx);
                                }))
                                .child(if is_vi { "Từ chối" } else { "Reject" }),
                        ),
                ),
        );
    }

    card
}
