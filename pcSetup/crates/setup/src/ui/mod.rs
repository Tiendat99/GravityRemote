pub mod app_state;
pub mod overview_view;
pub mod projects_view;
pub mod qr_view;
pub mod settings_view;
pub mod theme;

use std::sync::mpsc::{Receiver, Sender};
use std::time::Duration;

use gpui::{
    div, prelude::*, px, Context, FontWeight, IntoElement, Render, SharedString, Window,
    WindowControlArea,
};

use self::app_state::{
    spawn_backend_worker, BackendCommand, BackendEvent, DesktopProjectCandidate, NavTab, QrTab,
    SetupSnapshot, UpdateBannerState,
};
use self::overview_view::render_overview_view;
use self::projects_view::render_projects_view;
use self::settings_view::{render_diagnostics_view, render_security_view};
use self::theme::GpuiTheme;
use crate::gui::LaunchOptions;

pub struct GravitySetupApp {
    pub cmd_tx: Sender<BackendCommand>,
    pub nav_tab: NavTab,
    pub qr_tab: QrTab,
    pub is_dark: bool,
    pub snapshot: Option<SetupSnapshot>,
    pub discovered_projects: Vec<DesktopProjectCandidate>,
    pub update_state: UpdateBannerState,
    pub logs: Vec<String>,
    pub busy_action: Option<String>,
    pub toast: Option<(String, bool)>,
    pub port_draft: u16,
    pub confirm_uninstall: bool,
    pub optimistic_lang: Option<String>,
    pending_close: bool,
}

impl GravitySetupApp {
    pub fn new(launch_opts: LaunchOptions, _window: &mut Window, cx: &mut Context<Self>) -> Self {
        let initial_tab = if launch_opts.open_updates {
            NavTab::Diagnostics
        } else {
            NavTab::Overview
        };
        let (cmd_tx, ev_rx) = spawn_backend_worker(launch_opts);
        let _ = cmd_tx.send(BackendCommand::Init);

        Self::start_event_pump(ev_rx, cx);
        Self::start_pair_poll_pump(cmd_tx.clone(), cx);

        Self {
            cmd_tx,
            nav_tab: initial_tab,
            qr_tab: QrTab::Lan,
            is_dark: true,
            snapshot: None,
            discovered_projects: Vec::new(),
            update_state: UpdateBannerState::Idle,
            logs: Vec::new(),
            busy_action: None,
            toast: None,
            port_draft: 8765,
            confirm_uninstall: false,
            optimistic_lang: None,
            pending_close: false,
        }
    }

    fn start_pair_poll_pump(cmd_tx: Sender<BackendCommand>, cx: &mut Context<Self>) {
        cx.spawn(async move |this, cx| loop {
            cx.background_executor()
                .timer(Duration::from_millis(1500))
                .await;
            let should_poll = this
                .read_with(cx, |app, _| {
                    let overview = app.nav_tab == NavTab::Overview;
                    let has_active_pair = app
                        .snapshot
                        .as_ref()
                        .map(|s| s.pair_window_open || !s.pending_challenges.is_empty())
                        .unwrap_or(false);
                    overview && has_active_pair
                })
                .unwrap_or(false);
            if should_poll {
                let _ = cmd_tx.send(BackendCommand::PollPairStatus);
            }
        })
        .detach();
    }

    fn start_event_pump(ev_rx: Receiver<BackendEvent>, cx: &mut Context<Self>) {
        cx.spawn(async move |this, cx| loop {
            cx.background_executor()
                .timer(Duration::from_millis(60))
                .await;
            let mut batch = Vec::new();
            while let Ok(ev) = ev_rx.try_recv() {
                batch.push(ev);
            }
            if batch.is_empty() {
                continue;
            }
            let updated = this.update(cx, |app, cx| {
                for ev in batch {
                    app.apply_backend_event(ev);
                }
                cx.notify();
            });
            if updated.is_err() {
                break;
            }
        })
        .detach();
    }

    fn apply_backend_event(&mut self, ev: BackendEvent) {
        match ev {
            BackendEvent::FullState(snap) => {
                if self.snapshot.is_none() {
                    self.port_draft = snap.config.port;
                    if snap.open_updates {
                        self.nav_tab = NavTab::Diagnostics;
                    }
                    if let Some(ref note) = snap.auto_upgrade_notice {
                        self.toast = Some((note.clone(), false));
                    }
                }
                if let Some(ref opt) = self.optimistic_lang {
                    if opt.eq_ignore_ascii_case(&snap.config.language) {
                        self.optimistic_lang = None;
                    }
                }
                self.snapshot = Some(*snap);
            }
            BackendEvent::Log(line) => {
                self.logs.push(line);
                if self.logs.len() > 250 {
                    let drop_n = self.logs.len() - 250;
                    self.logs.drain(0..drop_n);
                }
            }
            BackendEvent::ActionStatus {
                action,
                busy,
                message,
                is_error,
            } => {
                self.busy_action = if busy { Some(action) } else { None };
                if !message.is_empty() {
                    self.toast = Some((message, is_error));
                }
            }
            BackendEvent::DesktopProjects(list) => {
                self.discovered_projects = list;
            }
            BackendEvent::UpdateStatus(st) => {
                self.update_state = *st;
            }
            BackendEvent::CloseWindow => {
                self.pending_close = true;
            }
        }
    }

    pub fn dispatch(&mut self, cmd: BackendCommand, cx: &mut Context<Self>) {
        let _ = self.cmd_tx.send(cmd);
        cx.notify();
    }

    pub fn is_vi(&self) -> bool {
        if let Some(ref lang) = self.optimistic_lang {
            return !lang.eq_ignore_ascii_case("en");
        }
        self.snapshot
            .as_ref()
            .map(|s| !s.config.language.eq_ignore_ascii_case("en"))
            .unwrap_or(true)
    }

    fn render_titlebar(&self, theme: GpuiTheme, cx: &mut Context<Self>) -> impl IntoElement {
        let is_vi = self.is_vi();
        let agent_running = self
            .snapshot
            .as_ref()
            .map(|s| s.readiness.agent_running)
            .unwrap_or(false);

        div()
            .h(px(44.0))
            .w_full()
            .px(px(14.0))
            .flex()
            .items_center()
            .justify_between()
            .bg(theme.sidebar_bg)
            .border_b_1()
            .border_color(theme.border)
            .child(
                div()
                    .flex_1()
                    .h_full()
                    .flex()
                    .items_center()
                    .gap(px(10.0))
                    .window_control_area(WindowControlArea::Drag)
                    .child(
                        div()
                            .px(px(8.0))
                            .py(px(3.0))
                            .rounded(px(8.0))
                            .bg(theme.primary_btn_bg)
                            .text_size(px(11.5))
                            .font_weight(FontWeight::BOLD)
                            .text_color(theme.primary_btn_fg)
                            .child("G"),
                    )
                    .child(
                        div()
                            .text_size(px(13.0))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(theme.text_primary)
                            .child("Gravity Remote"),
                    )
                    .child(
                        div()
                            .px(px(8.0))
                            .py(px(2.5))
                            .rounded(px(99.0))
                            .bg(if agent_running {
                                theme.ok_soft
                            } else {
                                theme.warn_soft
                            })
                            .text_size(px(10.5))
                            .font_weight(FontWeight::SEMIBOLD)
                            .text_color(if agent_running {
                                theme.ok
                            } else {
                                theme.warn
                            })
                            .child(if agent_running {
                                if is_vi { "Sẵn sàng" } else { "Ready" }
                            } else {
                                if is_vi { "Đang tắt" } else { "Stopped" }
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
                            .id("title_tray_btn")
                            .px(px(11.0))
                            .py(px(5.0))
                            .rounded(px(99.0))
                            .cursor_pointer()
                            .bg(theme.elevated_bg)
                            .border_1()
                            .border_color(theme.border)
                            .text_size(px(11.5))
                            .font_weight(FontWeight::MEDIUM)
                            .text_color(theme.text_primary)
                            .on_click(cx.listener(|this, _, _, cx| {
                                this.dispatch(BackendCommand::MinimizeToTray, cx);
                            }))
                            .child(if is_vi {
                                "Thu về khay"
                            } else {
                                "Minimize to Tray"
                            }),
                    )
                    .child(
                        div()
                            .id("win_min_btn")
                            .w(px(28.0))
                            .h(px(26.0))
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(px(7.0))
                            .cursor_pointer()
                            .text_size(px(12.0))
                            .text_color(theme.text_secondary)
                            .window_control_area(WindowControlArea::Min)
                            .on_click(|_, window, _| window.minimize_window())
                            .child("—"),
                    )
                    .child(
                        div()
                            .id("win_max_btn")
                            .w(px(28.0))
                            .h(px(26.0))
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(px(7.0))
                            .cursor_pointer()
                            .text_size(px(12.0))
                            .text_color(theme.text_secondary)
                            .window_control_area(WindowControlArea::Max)
                            .on_click(|_, window, _| window.zoom_window())
                            .child("□"),
                    )
                    .child(
                        div()
                            .id("win_close_btn")
                            .w(px(28.0))
                            .h(px(26.0))
                            .flex()
                            .items_center()
                            .justify_center()
                            .rounded(px(7.0))
                            .cursor_pointer()
                            .text_size(px(12.0))
                            .text_color(theme.text_secondary)
                            .window_control_area(WindowControlArea::Close)
                            .on_click(|_, window, _| window.remove_window())
                            .child("✕"),
                    ),
            )
    }

    fn render_sidebar(&self, theme: GpuiTheme, cx: &mut Context<Self>) -> impl IntoElement {
        let is_vi = self.is_vi();
        let next_lang = if is_vi { "en" } else { "vi" };
        let version = self
            .snapshot
            .as_ref()
            .map(|s| format!("v{}", s.app_version))
            .unwrap_or_else(|| format!("v{}", gravity_remote_core::APP_VERSION));

        let nav_item = |id: &'static str, label: &'static str, tab: NavTab| {
            let active = self.nav_tab == tab;
            div()
                .id(id)
                .w_full()
                .px(px(12.0))
                .py(px(9.0))
                .rounded(px(12.0))
                .cursor_pointer()
                .bg(if active {
                    theme.elevated_bg
                } else {
                    theme.sidebar_bg
                })
                .border_1()
                .border_color(if active {
                    theme.border
                } else {
                    theme.sidebar_bg
                })
                .text_size(px(13.0))
                .font_weight(if active {
                    FontWeight::SEMIBOLD
                } else {
                    FontWeight::MEDIUM
                })
                .text_color(if active {
                    theme.text_primary
                } else {
                    theme.text_secondary
                })
                .on_click(cx.listener(move |this, _, _, cx| {
                    this.nav_tab = tab;
                    cx.notify();
                }))
                .child(label)
        };

        div()
            .w(px(224.0))
            .h_full()
            .p(px(14.0))
            .flex()
            .flex_col()
            .justify_between()
            .bg(theme.sidebar_bg)
            .border_r_1()
            .border_color(theme.border)
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(6.0))
                    .child(nav_item(
                        "nav_overview",
                        if is_vi {
                            "Tổng quan & QR"
                        } else {
                            "Overview & QR"
                        },
                        NavTab::Overview,
                    ))
                    .child(nav_item(
                        "nav_projects",
                        if is_vi { "Dự án" } else { "Projects" },
                        NavTab::Projects,
                    ))
                    .child(nav_item(
                        "nav_security",
                        if is_vi {
                            "Bảo mật & Cài đặt"
                        } else {
                            "Security & Settings"
                        },
                        NavTab::Security,
                    ))
                    .child(nav_item(
                        "nav_diagnostics",
                        if is_vi {
                            "Chẩn đoán & Cập nhật"
                        } else {
                            "Diagnostics & Updates"
                        },
                        NavTab::Diagnostics,
                    )),
            )
            .child(
                div()
                    .flex()
                    .flex_col()
                    .gap(px(8.0))
                    .child(
                        div()
                            .flex()
                            .items_center()
                            .gap(px(6.0))
                            .child(
                                div()
                                    .id("btn_theme_toggle")
                                    .flex_1()
                                    .px(px(10.0))
                                    .py(px(6.0))
                                    .rounded(px(10.0))
                                    .cursor_pointer()
                                    .bg(theme.elevated_bg)
                                    .border_1()
                                    .border_color(theme.border)
                                    .text_size(px(11.5))
                                    .text_color(theme.text_primary)
                                    .on_click(cx.listener(|this, _, _, cx| {
                                        this.is_dark = !this.is_dark;
                                        cx.notify();
                                    }))
                                    .child(if self.is_dark {
                                        if is_vi { "OLED Tối" } else { "Dark" }
                                    } else if is_vi {
                                        "Sáng"
                                    } else {
                                        "Light"
                                    }),
                            )
                            .child(
                                div()
                                    .id("btn_lang_toggle")
                                    .px(px(10.0))
                                    .py(px(6.0))
                                    .rounded(px(10.0))
                                    .cursor_pointer()
                                    .bg(theme.elevated_bg)
                                    .border_1()
                                    .border_color(theme.border)
                                    .text_size(px(11.5))
                                    .font_weight(FontWeight::SEMIBOLD)
                                    .text_color(theme.accent)
                                    .on_click(cx.listener(move |this, _, _, cx| {
                                        this.optimistic_lang = Some(next_lang.to_string());
                                        this.dispatch(
                                            BackendCommand::SetLanguage(next_lang.to_string()),
                                            cx,
                                        );
                                    }))
                                    .child(if is_vi { "VI" } else { "EN" }),
                            ),
                    )
                    .child(
                        div()
                            .px(px(4.0))
                            .text_size(px(11.0))
                            .text_color(theme.text_muted)
                            .child(SharedString::from(format!("{} · Native GPUI", version))),
                    ),
            )
    }
}

impl Render for GravitySetupApp {
    fn render(&mut self, window: &mut Window, cx: &mut Context<Self>) -> impl IntoElement {
        if self.pending_close {
            self.pending_close = false;
            window.remove_window();
        }

        let theme = GpuiTheme::for_mode(self.is_dark);

        let content = match self.nav_tab {
            NavTab::Overview => render_overview_view(self, theme, cx).into_any_element(),
            NavTab::Projects => render_projects_view(self, theme, cx).into_any_element(),
            NavTab::Security => render_security_view(self, theme, cx).into_any_element(),
            NavTab::Diagnostics => render_diagnostics_view(self, theme, cx).into_any_element(),
        };

        let notice_banner = self.toast.as_ref().map(|(msg, is_err)| {
            div()
                .flex()
                .items_center()
                .justify_between()
                .px(px(14.0))
                .py(px(9.0))
                .rounded(px(12.0))
                .bg(if *is_err {
                    theme.danger_soft
                } else {
                    theme.accent_soft
                })
                .border_1()
                .border_color(theme.border)
                .child(
                    div()
                        .text_size(px(12.5))
                        .font_weight(FontWeight::MEDIUM)
                        .text_color(if *is_err {
                            theme.danger
                        } else {
                            theme.accent
                        })
                        .child(SharedString::from(msg.clone())),
                )
                .child(
                    div()
                        .id("btn_dismiss_toast")
                        .cursor_pointer()
                        .text_size(px(12.0))
                        .text_color(theme.text_muted)
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.toast = None;
                            cx.notify();
                        }))
                        .child("✕"),
                )
        });

        div()
            .size_full()
            .flex()
            .flex_col()
            .bg(theme.bg_canvas)
            .text_color(theme.text_primary)
            .child(self.render_titlebar(theme, cx))
            .child(
                div()
                    .flex_1()
                    .w_full()
                    .flex()
                    .flex_row()
                    .overflow_hidden()
                    .child(self.render_sidebar(theme, cx))
                    .child(
                        div()
                            .id("main_scroll_area")
                            .flex_1()
                            .h_full()
                            .overflow_y_scroll()
                            .p(px(20.0))
                            .flex()
                            .flex_col()
                            .gap(px(14.0))
                            .children(notice_banner)
                            .child(content),
                    ),
            )
    }
}
