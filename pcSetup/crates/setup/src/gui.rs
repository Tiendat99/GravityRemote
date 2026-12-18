use gpui::{
    prelude::*, px, size, Bounds, TitlebarOptions, WindowBounds, WindowOptions,
};

use crate::ui::GravitySetupApp;

#[derive(Debug, Clone, Default)]
pub struct LaunchOptions {
    pub open_updates: bool,
    pub upgraded_from: Option<String>,
}

pub fn run_gui(launch_opts: LaunchOptions) -> Result<(), String> {
    gpui_platform::application().run(move |cx| {
        let bounds = Bounds::centered(None, size(px(1080.0), px(720.0)), cx);
        let options = WindowOptions {
            window_bounds: Some(WindowBounds::Windowed(bounds)),
            titlebar: Some(TitlebarOptions {
                title: Some("Gravity Remote — Setup & Control".into()),
                appears_transparent: true,
                traffic_light_position: None,
            }),
            window_min_size: Some(size(px(860.0), px(580.0))),
            ..Default::default()
        };

        let task = cx.open_window(options, move |window, cx| {
            cx.new(|cx| GravitySetupApp::new(launch_opts, window, cx))
        });
        cx.spawn(async move |cx| {
            if let Err(err) = task.await {
                eprintln!("Failed opening GPUI window: {:#}", err);
                cx.update(|cx| cx.quit());
            }
        })
        .detach();
    });
    Ok(())
}
