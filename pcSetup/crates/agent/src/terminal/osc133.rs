#[derive(Debug, Clone, PartialEq, Eq)]
pub enum Osc133Event {
    PromptStart,
    CommandReady,
    CommandStart,
    CommandFinished {
        exit_code: i32,
        marker: Option<String>,
    },
}

/// Stateful OSC 133 parser that handles escape sequences split across arbitrary byte chunks.
/// Recognizes `ESC ] 133 ; A/B/C/D[;exit[;marker]] (BEL | ESC \)`.
#[derive(Debug, Default)]
pub struct Osc133Parser {
    state: ParseState,
    buf: Vec<u8>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
enum ParseState {
    #[default]
    Ground,
    SawEsc,
    InOsc,
    InOscSawEsc,
}

impl Osc133Parser {
    pub fn push_bytes(&mut self, chunk: &[u8]) -> Vec<Osc133Event> {
        let mut events = Vec::new();
        for &b in chunk {
            match self.state {
                ParseState::Ground => {
                    if b == 0x1B {
                        self.state = ParseState::SawEsc;
                    }
                }
                ParseState::SawEsc => {
                    if b == b']' {
                        self.buf.clear();
                        self.state = ParseState::InOsc;
                    } else if b == 0x1B {
                        self.state = ParseState::SawEsc;
                    } else {
                        self.state = ParseState::Ground;
                    }
                }
                ParseState::InOsc => {
                    if b == 0x07 {
                        if let Some(ev) = Self::decode_osc(&self.buf) {
                            events.push(ev);
                        }
                        self.buf.clear();
                        self.state = ParseState::Ground;
                    } else if b == 0x1B {
                        self.state = ParseState::InOscSawEsc;
                    } else if self.buf.len() < 512 {
                        self.buf.push(b);
                    } else {
                        self.buf.clear();
                        self.state = ParseState::Ground;
                    }
                }
                ParseState::InOscSawEsc => {
                    if b == b'\\' {
                        if let Some(ev) = Self::decode_osc(&self.buf) {
                            events.push(ev);
                        }
                        self.buf.clear();
                        self.state = ParseState::Ground;
                    } else if b == b']' {
                        self.buf.clear();
                        self.state = ParseState::InOsc;
                    } else {
                        self.buf.clear();
                        self.state = ParseState::Ground;
                    }
                }
            }
        }
        events
    }

    fn decode_osc(raw: &[u8]) -> Option<Osc133Event> {
        let s = std::str::from_utf8(raw).ok()?;
        let rest = s.strip_prefix("133;")?;
        let mut parts = rest.split(';');
        match parts.next()? {
            "A" => Some(Osc133Event::PromptStart),
            "B" => Some(Osc133Event::CommandReady),
            "C" => Some(Osc133Event::CommandStart),
            "D" => {
                let exit_code = parts
                    .next()
                    .and_then(|v| v.trim().parse::<i32>().ok())
                    .unwrap_or(0);
                let marker = parts
                    .next()
                    .map(str::trim)
                    .filter(|v| !v.is_empty())
                    .map(str::to_string);
                Some(Osc133Event::CommandFinished { exit_code, marker })
            }
            _ => None,
        }
    }
}

/// Strips ANSI CSI (`ESC [ ...`) and OSC (`ESC ] ... BEL/ST`) control sequences from text
/// so AI tools (`read_run_output`, `read_terminal`) and failure diagnosers read clean logs.
pub fn strip_ansi_and_osc(input: &str) -> String {
    let mut out = String::with_capacity(input.len());
    let bytes = input.as_bytes();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == 0x1B {
            if i + 1 < bytes.len() {
                match bytes[i + 1] {
                    b'[' => {
                        // CSI sequence ends at byte 0x40..=0x7E
                        i += 2;
                        while i < bytes.len() && !(0x40..=0x7E).contains(&bytes[i]) {
                            i += 1;
                        }
                        if i < bytes.len() {
                            i += 1;
                        }
                        continue;
                    }
                    b']' => {
                        // OSC sequence ends at BEL (0x07) or ST (ESC \)
                        i += 2;
                        while i < bytes.len() {
                            if bytes[i] == 0x07 {
                                i += 1;
                                break;
                            }
                            if bytes[i] == 0x1B && i + 1 < bytes.len() && bytes[i + 1] == b'\\' {
                                i += 2;
                                break;
                            }
                            i += 1;
                        }
                        continue;
                    }
                    _ => {
                        i += 2;
                        continue;
                    }
                }
            } else {
                break;
            }
        }
        // Decode valid UTF-8 char starting at i
        if let Some(ch) = input[i..].chars().next() {
            if ch == '\r' {
                // Normalize CRLF or bare CR away unless standalone
                if !input[i + 1..].starts_with('\n') {
                    // keep progress line updates separated cleanly
                }
            } else if !ch.is_control() || ch == '\n' || ch == '\t' {
                out.push(ch);
            }
            i += ch.len_utf8();
        } else {
            i += 1;
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_osc133_split_chunks_and_ansi_strip() {
        let mut p = Osc133Parser::default();
        assert!(p.push_bytes(b"\x1b]133;D;4").is_empty());
        let evs = p.push_bytes(b"2;gravity\x07\x1b]133;A\x07PS C:\\> \x1b]133;B\x07");
        assert_eq!(
            evs,
            vec![
                Osc133Event::CommandFinished {
                    exit_code: 42,
                    marker: Some("gravity".to_string()),
                },
                Osc133Event::PromptStart,
                Osc133Event::CommandReady,
            ]
        );
        let cleaned = strip_ansi_and_osc("\x1b[31mError\x1b[0m\x1b]133;D;1;gravity\x07\nline 2");
        assert_eq!(cleaned, "Error\nline 2");
    }
}
