use gpui::{hsla, rgb, Hsla};

#[derive(Clone, Copy)]
pub struct GpuiTheme {
    pub bg_canvas: Hsla,
    pub sidebar_bg: Hsla,
    pub card_bg: Hsla,
    pub elevated_bg: Hsla,
    pub border: Hsla,
    pub text_primary: Hsla,
    pub text_secondary: Hsla,
    pub text_muted: Hsla,
    pub accent: Hsla,
    pub accent_soft: Hsla,
    pub ok: Hsla,
    pub ok_soft: Hsla,
    pub warn: Hsla,
    pub warn_soft: Hsla,
    pub danger: Hsla,
    pub danger_soft: Hsla,
    pub primary_btn_bg: Hsla,
    pub primary_btn_fg: Hsla,
}

impl GpuiTheme {
    pub fn obsidian() -> Self {
        Self {
            bg_canvas: rgb(0x0B0B0D).into(),
            sidebar_bg: rgb(0x111215).into(),
            card_bg: rgb(0x16171A).into(),
            elevated_bg: rgb(0x202226).into(),
            border: rgb(0x2B2E36).into(),
            text_primary: rgb(0xF3F4F6).into(),
            text_secondary: rgb(0xA1A6B3).into(),
            text_muted: rgb(0x727785).into(),
            accent: rgb(0x8AB4F8).into(),
            accent_soft: hsla(217.0 / 360.0, 0.88, 0.76, 0.14),
            ok: rgb(0x6DD58C).into(),
            ok_soft: hsla(138.0 / 360.0, 0.56, 0.63, 0.14),
            warn: rgb(0xFBC02D).into(),
            warn_soft: hsla(43.0 / 360.0, 0.96, 0.58, 0.15),
            danger: rgb(0xF2B8B5).into(),
            danger_soft: hsla(3.0 / 360.0, 0.70, 0.83, 0.15),
            primary_btn_bg: rgb(0xF3F4F6).into(),
            primary_btn_fg: rgb(0x0B0B0D).into(),
        }
    }

    pub fn light() -> Self {
        Self {
            bg_canvas: rgb(0xFFFFFF).into(),
            sidebar_bg: rgb(0xF5F6FA).into(),
            card_bg: rgb(0xF5F6FA).into(),
            elevated_bg: rgb(0xECEFF5).into(),
            border: rgb(0xE1E5EE).into(),
            text_primary: rgb(0x14161A).into(),
            text_secondary: rgb(0x4B505B).into(),
            text_muted: rgb(0x7B818E).into(),
            accent: rgb(0x0B57D0).into(),
            accent_soft: hsla(217.0 / 360.0, 0.90, 0.43, 0.11),
            ok: rgb(0x146C2E).into(),
            ok_soft: hsla(138.0 / 360.0, 0.68, 0.25, 0.11),
            warn: rgb(0xB06000).into(),
            warn_soft: hsla(33.0 / 360.0, 1.00, 0.35, 0.11),
            danger: rgb(0xB3261E).into(),
            danger_soft: hsla(3.0 / 360.0, 0.71, 0.41, 0.11),
            primary_btn_bg: rgb(0x14161A).into(),
            primary_btn_fg: rgb(0xFFFFFF).into(),
        }
    }

    pub fn for_mode(is_dark: bool) -> Self {
        if is_dark {
            Self::obsidian()
        } else {
            Self::light()
        }
    }
}
