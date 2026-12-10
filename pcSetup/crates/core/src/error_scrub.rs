//! Privacy-safe error & diagnostic log scrubber.
//! Strips API keys (`sk-`, `gh*_`, `AKIA*`), JWTs (`eyJ...`), `Bearer` tokens,
//! query-string secrets, and OS user profile paths before writing logs or diagnostics.

use serde_json::Value;

const REDACTED: &str = "[REDACTED]";

fn is_token_char(b: u8) -> bool {
    b.is_ascii_alphanumeric() || matches!(b, b'_' | b'-' | b'.' | b'+' | b'/' | b'=')
}

fn is_jwt_char(b: u8) -> bool {
    b.is_ascii_alphanumeric() || matches!(b, b'_' | b'-')
}

/// Scrubs secrets, bearer headers, query tokens, and local OS usernames from arbitrary text.
pub fn scrub_text(input: &str) -> String {
    let mut s = scrub_bearer_and_query_params(input);
    s = scrub_prefixed_secrets(&s);
    s = scrub_jwts(&s);
    s = scrub_user_paths(&s);
    s
}

/// Recursively scrubs all string values in a `serde_json::Value` in-place.
pub fn scrub_json_value(val: &mut Value) {
    match val {
        Value::String(s) => {
            *s = scrub_text(s);
        }
        Value::Array(arr) => {
            for item in arr.iter_mut() {
                scrub_json_value(item);
            }
        }
        Value::Object(map) => {
            for (k, v) in map.iter_mut() {
                let low = k.to_ascii_lowercase();
                if matches!(
                    low.as_str(),
                    "access_token"
                        | "refresh_token"
                        | "token"
                        | "secret"
                        | "pairing_pin"
                        | "api_key"
                        | "authorization"
                ) && v.is_string()
                {
                    *v = Value::String(REDACTED.to_string());
                    continue;
                }
                scrub_json_value(v);
            }
        }
        _ => {}
    }
}

fn scrub_bearer_and_query_params(input: &str) -> String {
    let bytes = input.as_bytes();
    let len = bytes.len();
    let mut out = String::with_capacity(len);
    let mut i = 0;

    while i < len {
        // Check "Bearer <token>" (case-insensitive)
        if i + 7 <= len
            && bytes
                .get(i..i + 7)
                .map(|w| w.eq_ignore_ascii_case(b"bearer "))
                .unwrap_or(false)
        {
            let mut j = i + 7;
            while j < len && bytes[j] == b' ' {
                j += 1;
            }
            let start_tok = j;
            while j < len && is_token_char(bytes[j]) {
                j += 1;
            }
            if j - start_tok >= 8 {
                out.push_str(&input[i..start_tok]);
                out.push_str(REDACTED);
                i = j;
                continue;
            }
        }

        // Check query parameters: (?|&)(token|sec|pin|secret|apikey|api_key|ticket)=<val>
        if (bytes[i] == b'?' || bytes[i] == b'&') && i + 2 < len {
            let rest = &input[i + 1..];
            if let Some(eq_rel) = rest.find('=') {
                let key = &rest[..eq_rel];
                if matches!(
                    key.to_ascii_lowercase().as_str(),
                    "token" | "sec" | "pin" | "secret" | "apikey" | "api_key" | "ticket" | "access_token"
                ) {
                    let val_start = i + 1 + eq_rel + 1;
                    let mut val_end = val_start;
                    while val_end < len
                        && !matches!(
                            bytes[val_end],
                            b'&' | b' ' | b'\t' | b'\r' | b'\n' | b'"' | b'\'' | b')' | b'>'
                        )
                    {
                        val_end += 1;
                    }
                    if val_end > val_start {
                        out.push_str(&input[i..val_start]);
                        out.push_str(REDACTED);
                        i = val_end;
                        continue;
                    }
                }
            }
        }

        let ch = input[i..].chars().next().unwrap();
        out.push(ch);
        i += ch.len_utf8();
    }

    out
}

fn scrub_prefixed_secrets(input: &str) -> String {
    const PREFIXES: &[(&str, usize)] = &[
        ("sk-ant-", 12),
        ("sk-proj-", 12),
        ("sk-", 16),
        ("github_pat_", 16),
        ("ghp_", 12),
        ("gho_", 12),
        ("ghu_", 12),
        ("ghs_", 12),
        ("ghr_", 12),
        ("AKIA", 16),
        ("AIza", 20),
    ];

    let bytes = input.as_bytes();
    let len = bytes.len();
    let mut out = String::with_capacity(len);
    let mut i = 0;

    while i < len {
        let mut matched = false;
        let prev_ok = i == 0 || !bytes[i - 1].is_ascii_alphanumeric();
        if prev_ok {
            for &(prefix, min_tail) in PREFIXES {
                if input[i..].starts_with(prefix) {
                    let tail_start = i + prefix.len();
                    let mut j = tail_start;
                    while j < len
                        && (bytes[j].is_ascii_alphanumeric() || bytes[j] == b'_' || bytes[j] == b'-')
                    {
                        j += 1;
                    }
                    if j - tail_start >= min_tail {
                        out.push_str(REDACTED);
                        i = j;
                        matched = true;
                        break;
                    }
                }
            }
        }
        if !matched {
            let ch = input[i..].chars().next().unwrap();
            out.push(ch);
            i += ch.len_utf8();
        }
    }

    out
}

fn scrub_jwts(input: &str) -> String {
    let bytes = input.as_bytes();
    let len = bytes.len();
    let mut out = String::with_capacity(len);
    let mut i = 0;

    while i < len {
        let prev_ok = i == 0 || !bytes[i - 1].is_ascii_alphanumeric();
        if prev_ok && input[i..].starts_with("eyJ") {
            let mut j = i;
            let mut dot_count = 0usize;
            let mut seg_lens = [0usize; 3];
            while j < len && (is_jwt_char(bytes[j]) || bytes[j] == b'.') {
                if bytes[j] == b'.' {
                    dot_count += 1;
                    if dot_count > 2 {
                        break;
                    }
                } else if dot_count < 3 {
                    seg_lens[dot_count] += 1;
                }
                j += 1;
            }
            if dot_count == 2 && seg_lens[0] >= 8 && seg_lens[1] >= 8 && seg_lens[2] >= 8 {
                out.push_str(REDACTED);
                i = j;
                continue;
            }
        }
        let ch = input[i..].chars().next().unwrap();
        out.push(ch);
        i += ch.len_utf8();
    }

    out
}

fn scrub_user_paths(input: &str) -> String {
    let bytes = input.as_bytes();
    let len = bytes.len();
    let mut out = String::with_capacity(len);
    let mut i = 0;

    while i < len {
        // Match `<Drive>:\Users\<name>` or `<Drive>:/Users/<name>`
        if i + 9 < len
            && bytes[i].is_ascii_alphabetic()
            && bytes[i + 1] == b':'
            && (bytes[i + 2] == b'\\' || bytes[i + 2] == b'/')
            && bytes[i + 3..i + 8].eq_ignore_ascii_case(b"users")
            && (bytes[i + 8] == b'\\' || bytes[i + 8] == b'/')
        {
            let sep = bytes[i + 8];
            let name_start = i + 9;
            let mut name_end = name_start;
            while name_end < len
                && !matches!(
                    bytes[name_end],
                    b'\\' | b'/' | b' ' | b'\t' | b'\r' | b'\n' | b'"' | b'\'' | b')' | b',' | b';'
                )
            {
                name_end += 1;
            }
            if name_end > name_start {
                let uname = &input[name_start..name_end];
                if !uname.eq_ignore_ascii_case("public") && uname != "[USER]" {
                    out.push_str(&input[i..name_start]);
                    out.push_str("[USER]");
                    let _ = sep;
                    i = name_end;
                    continue;
                }
            }
        }

        // Match `/Users/<name>` or `/home/<name>`
        let unix_prefix_len = if input[i..].starts_with("/Users/") {
            Some(7)
        } else if input[i..].starts_with("/home/") {
            Some(6)
        } else {
            None
        };
        if let Some(plen) = unix_prefix_len {
            let name_start = i + plen;
            let mut name_end = name_start;
            while name_end < len
                && !matches!(
                    bytes[name_end],
                    b'/' | b' ' | b'\t' | b'\r' | b'\n' | b'"' | b'\'' | b')' | b',' | b';'
                )
            {
                name_end += 1;
            }
            if name_end > name_start && &input[name_start..name_end] != "[USER]" {
                out.push_str(&input[i..name_start]);
                out.push_str("[USER]");
                i = name_end;
                continue;
            }
        }

        let ch = input[i..].chars().next().unwrap();
        out.push(ch);
        i += ch.len_utf8();
    }

    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_scrub_secrets_tokens_jwts_and_paths() {
        let raw = "Error at C:\\Users\\AliceDev\\project\\main.rs: \
                   Authorization: Bearer supersecrettoken123456 \
                   key=sk-ant-api03-abcdefghijklmnop1234 \
                   gh=ghp_1234567890abcdef123456 \
                   aws=AKIAIOSFODNN7EXAMPLE \
                   jwt=eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c \
                   ws://host/ws?token=abcdef0123456789&sec=xyz999 \
                   unix=/home/bobuser/.ssh/id_ed25519";

        let scrubbed = scrub_text(raw);
        assert!(!scrubbed.contains("AliceDev"), "{}", scrubbed);
        assert!(!scrubbed.contains("bobuser"), "{}", scrubbed);
        assert!(!scrubbed.contains("supersecrettoken123456"), "{}", scrubbed);
        assert!(!scrubbed.contains("sk-ant-"), "{}", scrubbed);
        assert!(!scrubbed.contains("ghp_123456"), "{}", scrubbed);
        assert!(!scrubbed.contains("AKIAIOSFODNN7EXAMPLE"), "{}", scrubbed);
        assert!(!scrubbed.contains("eyJhbGciOiJIUzI1NiJ9"), "{}", scrubbed);
        assert!(!scrubbed.contains("abcdef0123456789"), "{}", scrubbed);
        assert!(!scrubbed.contains("xyz999"), "{}", scrubbed);
        assert!(scrubbed.contains("C:\\Users\\[USER]\\project\\main.rs"));
        assert!(scrubbed.contains("/home/[USER]/.ssh/id_ed25519"));
        assert!(scrubbed.contains("Bearer [REDACTED]"));
        assert!(scrubbed.contains("?token=[REDACTED]&sec=[REDACTED]"));
    }

    #[test]
    fn test_scrub_json_value_redacts_sensitive_keys() {
        let mut val = serde_json::json!({
            "access_token": "raw_token_value",
            "detail": "Failed reading C:\\Users\\SecretUser\\file.txt with sk-1234567890abcdefghij",
            "nested": {
                "pairing_pin": "123456",
                "safe_count": 42
            }
        });
        scrub_json_value(&mut val);
        assert_eq!(val["access_token"], "[REDACTED]");
        assert_eq!(val["nested"]["pairing_pin"], "[REDACTED]");
        assert_eq!(val["nested"]["safe_count"], 42);
        let detail = val["detail"].as_str().unwrap();
        assert!(!detail.contains("SecretUser"));
        assert!(!detail.contains("sk-1234567890"));
    }
}
