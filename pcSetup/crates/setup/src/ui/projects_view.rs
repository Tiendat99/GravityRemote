use gpui::{div, prelude::*, px, Context, FontWeight, IntoElement, SharedString};

use super::app_state::BackendCommand;
use super::theme::GpuiTheme;
use super::GravitySetupApp;

pub fn render_projects_view(
    app: &GravitySetupApp,
    theme: GpuiTheme,
    cx: &mut Context<GravitySetupApp>,
) -> impl IntoElement {
    let is_vi = app.is_vi();
    let projects = app
        .snapshot
        .as_ref()
        .map(|s| s.projects.clone())
        .unwrap_or_default();

    let header = div()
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
                .flex_col()
                .gap(px(3.0))
                .child(
                    div()
                        .text_size(px(16.0))
                        .font_weight(FontWeight::BOLD)
                        .text_color(theme.text_primary)
                        .child(if is_vi {
                            "Dự án & Thư mục làm việc"
                        } else {
                            "Projects & Workspaces"
                        }),
                )
                .child(
                    div()
                        .text_size(px(12.0))
                        .text_color(theme.text_secondary)
                        .child(if is_vi {
                            "Quản lý dự án hiển thị trên Android & PWA (chọn thư mục bằng Windows Dialog)"
                        } else {
                            "Manage workspaces synced to Android & PWA via native Windows dialog"
                        }),
                ),
        )
        .child(
            div()
                .flex()
                .flex_row()
                .items_center()
                .gap(px(10.0))
                .child(
                    div()
                        .id("btn_browse_project")
                        .px(px(14.0))
                        .py(px(8.0))
                        .rounded(px(99.0))
                        .cursor_pointer()
                        .bg(theme.primary_btn_bg)
                        .text_size(px(12.5))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(theme.primary_btn_fg)
                        .on_click(cx.listener(|this, _, _, cx| {
                            this.dispatch(BackendCommand::BrowseAndAddProject, cx);
                        }))
                        .child(if is_vi {
                            "+ Chọn thư mục dự án"
                        } else {
                            "+ Browse Folder"
                        }),
                )
                .child(
                    div()
                        .id("btn_discover_desktop")
                        .px(px(14.0))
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
                            this.dispatch(BackendCommand::DiscoverDesktopProjects, cx);
                        }))
                        .child(if is_vi {
                            "Đồng bộ từ Antigravity / Claude / Codex"
                        } else {
                            "Sync Desktop CLI Workspaces"
                        }),
                ),
        );

    let managed_section = div()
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
                .text_size(px(14.0))
                .font_weight(FontWeight::SEMIBOLD)
                .text_color(theme.text_primary)
                .child(SharedString::from(if is_vi {
                    format!("Dự án đang quản lý ({})", projects.len())
                } else {
                    format!("Managed Projects ({})", projects.len())
                })),
        )
        .child(if projects.is_empty() {
            div()
                .py(px(14.0))
                .text_size(px(12.5))
                .text_color(theme.text_muted)
                .child(if is_vi {
                    "Chưa có dự án nào. Hãy bấm '+ Chọn thư mục dự án' hoặc đồng bộ từ CLI."
                } else {
                    "No projects yet. Click '+ Browse Folder' or sync from Desktop CLIs."
                })
                .into_any_element()
        } else {
            div()
                .flex()
                .flex_col()
                .gap(px(8.0))
                .children(projects.into_iter().map(|proj| {
                    let pid = proj.id.clone();
                    let pid_rm = proj.id.clone();
                    let pinned = proj.pinned;
                    let pin_id = SharedString::from(format!("pin_proj_{}", proj.id));
                    let rm_id = SharedString::from(format!("rm_proj_{}", proj.id));
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .gap(px(10.0))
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
                                .gap(px(3.0))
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
                                                .child(SharedString::from(proj.name.clone())),
                                        )
                                        .when(proj.is_git, |row| {
                                            row.child(
                                                div()
                                                    .px(px(7.0))
                                                    .py(px(1.5))
                                                    .rounded(px(99.0))
                                                    .bg(theme.accent_soft)
                                                    .text_size(px(10.5))
                                                    .font_weight(FontWeight::SEMIBOLD)
                                                    .text_color(theme.accent)
                                                    .child("Git"),
                                            )
                                        })
                                        .when(pinned, |row| {
                                            row.child(
                                                div()
                                                    .px(px(7.0))
                                                    .py(px(1.5))
                                                    .rounded(px(99.0))
                                                    .bg(theme.warn_soft)
                                                    .text_size(px(10.5))
                                                    .font_weight(FontWeight::SEMIBOLD)
                                                    .text_color(theme.warn)
                                                    .child(if is_vi { "Đã ghim" } else { "Pinned" }),
                                            )
                                        }),
                                )
                                .child(
                                    div()
                                        .text_size(px(11.5))
                                        .text_color(theme.text_muted)
                                        .child(SharedString::from(proj.path.clone())),
                                ),
                        )
                        .child(
                            div()
                                .flex()
                                .items_center()
                                .gap(px(6.0))
                                .child(
                                    div()
                                        .id(pin_id)
                                        .px(px(10.0))
                                        .py(px(5.0))
                                        .rounded(px(99.0))
                                        .cursor_pointer()
                                        .bg(theme.card_bg)
                                        .border_1()
                                        .border_color(theme.border)
                                        .text_size(px(11.5))
                                        .text_color(if pinned {
                                            theme.warn
                                        } else {
                                            theme.text_secondary
                                        })
                                        .on_click(cx.listener(move |this, _, _, cx| {
                                            this.dispatch(
                                                BackendCommand::TogglePinProject {
                                                    id: pid.clone(),
                                                    pinned: !pinned,
                                                },
                                                cx,
                                            );
                                        }))
                                        .child(if pinned {
                                            if is_vi { "Bỏ ghim" } else { "Unpin" }
                                        } else if is_vi {
                                            "Ghim"
                                        } else {
                                            "Pin"
                                        }),
                                )
                                .child(
                                    div()
                                        .id(rm_id)
                                        .px(px(10.0))
                                        .py(px(5.0))
                                        .rounded(px(99.0))
                                        .cursor_pointer()
                                        .bg(theme.danger_soft)
                                        .text_size(px(11.5))
                                        .font_weight(FontWeight::MEDIUM)
                                        .text_color(theme.danger)
                                        .on_click(cx.listener(move |this, _, _, cx| {
                                            this.dispatch(
                                                BackendCommand::RemoveProject(pid_rm.clone()),
                                                cx,
                                            );
                                        }))
                                        .child(if is_vi { "Gỡ" } else { "Remove" }),
                                ),
                        )
                        .into_any_element()
                }))
                .into_any_element()
        });

    let mut root = div()
        .flex()
        .flex_col()
        .gap(px(14.0))
        .child(header)
        .child(managed_section);

    if !app.discovered_projects.is_empty() {
        let discovered = app.discovered_projects.clone();
        root = root.child(
            div()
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
                        .text_size(px(14.0))
                        .font_weight(FontWeight::SEMIBOLD)
                        .text_color(theme.text_primary)
                        .child(SharedString::from(if is_vi {
                            format!("Workspace phát hiện từ 3 CLI ({})", discovered.len())
                        } else {
                            format!("Discovered CLI Workspaces ({})", discovered.len())
                        })),
                )
                .children(discovered.into_iter().map(|cand| {
                    let add_id = SharedString::from(format!("add_cand_{}", cand.id));
                    let path = cand.path.clone();
                    let name = cand.name.clone();
                    div()
                        .flex()
                        .items_center()
                        .justify_between()
                        .gap(px(10.0))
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
                                        .child(SharedString::from(format!(
                                            "{} · {} chat",
                                            cand.name, cand.conversation_count
                                        ))),
                                )
                                .child(
                                    div()
                                        .text_size(px(11.5))
                                        .text_color(theme.text_muted)
                                        .child(SharedString::from(cand.path.clone())),
                                ),
                        )
                        .child(if cand.is_managed {
                            div()
                                .px(px(10.0))
                                .py(px(5.0))
                                .rounded(px(99.0))
                                .bg(theme.ok_soft)
                                .text_size(px(11.5))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.ok)
                                .child(if is_vi { "Đã thêm" } else { "Added" })
                                .into_any_element()
                        } else {
                            div()
                                .id(add_id)
                                .px(px(12.0))
                                .py(px(5.0))
                                .rounded(px(99.0))
                                .cursor_pointer()
                                .bg(theme.primary_btn_bg)
                                .text_size(px(11.5))
                                .font_weight(FontWeight::SEMIBOLD)
                                .text_color(theme.primary_btn_fg)
                                .on_click(cx.listener(move |this, _, _, cx| {
                                    this.dispatch(
                                        BackendCommand::AddDesktopProject {
                                            path: path.clone(),
                                            name: name.clone(),
                                        },
                                        cx,
                                    );
                                }))
                                .child(if is_vi { "+ Thêm" } else { "+ Add" })
                                .into_any_element()
                        })
                })),
        );
    }

    root
}
