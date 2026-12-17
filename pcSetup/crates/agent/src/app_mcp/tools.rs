use std::fs;
use std::path::PathBuf;

use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

pub const MAIN_SESSION_ONLY_TOOLS: &[&str] =
    &["wrap_up", "update_plan", "save_schedule", "delete_schedule"];

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MermaidLintError {
    pub line: usize,
    pub message: String,
    pub hint: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MermaidCheckResult {
    pub valid: bool,
    pub diagram_type: String,
    pub errors: Vec<MermaidLintError>,
}

const SUPPORTED_HEADERS: &[&str] = &[
    "flowchart",
    "graph",
    "sequencediagram",
    "statediagram",
    "statediagram-v2",
    "classdiagram",
    "erdiagram",
    "xychart-beta",
];

/// Deterministic pure-Rust Mermaid syntax checker used by `check_mermaid` MCP tool (EC-86)
/// so AI agents catch syntax errors before sending diagrams to `MathMermaidViews.kt`.
pub fn validate_mermaid_syntax(source: &str) -> MermaidCheckResult {
    let mut errors = Vec::new();
    let lines: Vec<&str> = source.lines().collect();
    let first_non_empty = lines
        .iter()
        .enumerate()
        .find(|(_, l)| {
            let t = l.trim();
            !t.is_empty() && !t.starts_with("%%")
        });

    let Some((_, header_line)) = first_non_empty else {
        errors.push(MermaidLintError {
            line: 1,
            message: "Empty Mermaid diagram".to_string(),
            hint: "Start with flowchart TD, sequenceDiagram, stateDiagram-v2, classDiagram, erDiagram, or xychart-beta".to_string(),
        });
        return MermaidCheckResult {
            valid: false,
            diagram_type: String::new(),
            errors,
        };
    };

    let header_token = header_line
        .split_whitespace()
        .next()
        .unwrap_or("")
        .to_ascii_lowercase();
    if !SUPPORTED_HEADERS.iter().any(|h| *h == header_token) {
        errors.push(MermaidLintError {
            line: 1,
            message: format!("Unsupported or invalid diagram header '{}'", header_line.trim()),
            hint: "Use flowchart TD/LR, sequenceDiagram, stateDiagram-v2, classDiagram, erDiagram, or xychart-beta".to_string(),
        });
    }

    let mut subgraph_depth: i32 = 0;
    let is_flow = header_token == "flowchart" || header_token == "graph";

    for (idx, raw_line) in lines.iter().enumerate() {
        let line_no = idx + 1;
        let trimmed = raw_line.trim();
        if trimmed.is_empty() || trimmed.starts_with("%%") {
            continue;
        }
        let lower = trimmed.to_ascii_lowercase();
        if lower.starts_with("subgraph ") || lower == "subgraph" {
            subgraph_depth += 1;
        } else if lower == "end" {
            subgraph_depth -= 1;
            if subgraph_depth < 0 {
                errors.push(MermaidLintError {
                    line: line_no,
                    message: "Unmatched 'end' without opening 'subgraph'".to_string(),
                    hint: "Remove extra 'end' or add matching 'subgraph'".to_string(),
                });
                subgraph_depth = 0;
            }
        }

        // Check HTML tags in labels (unsupported in native renderer / Mermaid strict mode)
        for tag in ["<script", "<div", "<span", "<img", "<br", "<b", "<i"] {
            if lower.contains(tag) {
                errors.push(MermaidLintError {
                    line: line_no,
                    message: format!("HTML tag '{}' is not allowed in Mermaid labels", tag),
                    hint: "Use plain text or newline instead of HTML tags".to_string(),
                });
                break;
            }
        }

        // Unescaped double quotes balance check
        let quote_count = trimmed.matches('"').count();
        if quote_count % 2 != 0 {
            errors.push(MermaidLintError {
                line: line_no,
                message: "Unclosed double quote in line".to_string(),
                hint: "Pair all double quotes around node labels".to_string(),
            });
        }

        // Check unquoted parentheses inside square-bracket flowchart labels: e.g. id[Label (Extra)]
        if is_flow {
            if let Some(open_sq) = trimmed.find('[') {
                if let Some(close_sq) = trimmed[open_sq + 1..].find(']') {
                    let inner = &trimmed[open_sq + 1..open_sq + 1 + close_sq];
                    if !inner.starts_with('"')
                        && (inner.contains('(') || inner.contains(')') || inner.contains('['))
                    {
                        errors.push(MermaidLintError {
                            line: line_no,
                            message: "Node label contains unquoted parentheses or brackets".to_string(),
                            hint: "Wrap the label in double quotes: id[\"Label (Info)\"]".to_string(),
                        });
                    }
                } else if !trimmed.contains("-->") && !trimmed.contains("---") {
                    errors.push(MermaidLintError {
                        line: line_no,
                        message: "Unclosed '[' bracket".to_string(),
                        hint: "Close node label with ']'".to_string(),
                    });
                }
            }
        }
    }

    if subgraph_depth > 0 {
        errors.push(MermaidLintError {
            line: lines.len().max(1),
            message: format!("{} unclosed 'subgraph' block(s)", subgraph_depth),
            hint: "Add matching 'end' for every 'subgraph'".to_string(),
        });
    }

    MermaidCheckResult {
        valid: errors.is_empty(),
        diagram_type: header_token,
        errors,
    }
}

pub fn enforce_max_words(text: &str, max_words: usize) -> String {
    let words: Vec<&str> = text.split_whitespace().collect();
    if words.len() <= max_words {
        words.join(" ")
    } else {
        format!("{}…", words[..max_words].join(" "))
    }
}

pub fn mcp_tools_list() -> Vec<Value> {
    vec![
        json!({
            "name": "wrap_up",
            "description": "Emit a concise end-of-turn Next-Step Action Card (<=40 words summary, 1-line question, 1-2 one-tap action chips).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "summary": { "type": "string", "description": "Summary <= 40 words" },
                    "question": { "type": "string" },
                    "actions": {
                        "type": "array",
                        "maxItems": 2,
                        "items": {
                            "type": "object",
                            "properties": {
                                "label": { "type": "string" },
                                "prompt": { "type": "string" },
                                "kind": { "type": "string" }
                            },
                            "required": ["label", "prompt"]
                        }
                    }
                },
                "required": ["summary"]
            }
        }),
        json!({
            "name": "update_plan",
            "description": "Update the live collapsible PlanCard (1-12 steps) for this session.",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "items": {
                        "type": "array",
                        "maxItems": 12,
                        "items": {
                            "type": "object",
                            "properties": {
                                "id": { "type": "string" },
                                "title": { "type": "string" },
                                "status": { "type": "string" },
                                "child_session_id": { "type": "string" }
                            },
                            "required": ["title", "status"]
                        }
                    },
                    "advance": { "type": "boolean" },
                    "done_id": { "type": "string" },
                    "start_id": { "type": "string" }
                }
            }
        }),
        json!({
            "name": "report_code_review",
            "description": "Submit structured code review findings (P0/P1/P2) for Guided Review Walk-Through.",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "scope": { "type": "string" },
                    "branch": { "type": "string" },
                    "summary": { "type": "string" },
                    "findings": { "type": "array" }
                },
                "required": ["scope", "summary", "findings"]
            }
        }),
        json!({
            "name": "check_mermaid",
            "description": "Validate Mermaid diagram syntax before returning it to mobile clients.",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "source": { "type": "string" }
                },
                "required": ["source"]
            }
        }),
        json!({
            "name": "read_run_output",
            "description": "Read ANSI-stripped Smart Run build/test/service output (<= 64 KB).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "run_id": { "type": "string" },
                    "project_id": { "type": "string" },
                    "step_id": { "type": "string" },
                    "max_bytes": { "type": "integer" }
                }
            }
        }),
        json!({
            "name": "list_terminals",
            "description": "List open PowerShell OSC 133 terminals for the project.",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "project_id": { "type": "string" }
                }
            }
        }),
        json!({
            "name": "open_terminal",
            "description": "Open a new hidden Windows PowerShell OSC 133 terminal (max 6 per project).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "project_id": { "type": "string" },
                    "title": { "type": "string" }
                }
            }
        }),
        json!({
            "name": "read_terminal",
            "description": "Read terminal output since seq with optional wait_for pattern/prompt.",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "terminal_id": { "type": "string" },
                    "since": { "type": "integer" },
                    "wait_for": { "type": "string" },
                    "timeout_ms": { "type": "integer" }
                },
                "required": ["terminal_id"]
            }
        }),
        json!({
            "name": "run_in_terminal",
            "description": "Run a shell command in an open terminal (enforces typing-guard and plan mode).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "terminal_id": { "type": "string" },
                    "command": { "type": "string" }
                },
                "required": ["terminal_id", "command"]
            }
        }),
        json!({
            "name": "send_keys",
            "description": "Send raw keys to an open terminal (enforces typing-guard and plan mode).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "terminal_id": { "type": "string" },
                    "keys": { "type": "string" }
                },
                "required": ["terminal_id", "keys"]
            }
        }),
        json!({
            "name": "save_schedule",
            "description": "Propose a scheduled task (requires user confirmation; forbids auto/bypass mode).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "id": { "type": "string" },
                    "name": { "type": "string" },
                    "project_id": { "type": "string" },
                    "prompt": { "type": "string" },
                    "trigger_kind": { "type": "string" },
                    "expression": { "type": "string" },
                    "minutes": { "type": "integer" },
                    "mode": { "type": "string" }
                },
                "required": ["name", "prompt", "trigger_kind"]
            }
        }),
        json!({
            "name": "delete_schedule",
            "description": "Propose deleting a scheduled task (requires user confirmation).",
            "inputSchema": {
                "type": "object",
                "properties": { "id": { "type": "string" } },
                "required": ["id"]
            }
        }),
        json!({
            "name": "send_message_to_session",
            "description": "Send a message to another session in the same/linked project (PeerLoopGuard enforced).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "to_session_id": { "type": "string" },
                    "message": { "type": "string" }
                },
                "required": ["to_session_id", "message"]
            }
        }),
        json!({
            "name": "start_session",
            "description": "Start a child session (enforces hard nesting depth <= 1).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "provider": { "type": "string" },
                    "model": { "type": "string" },
                    "prompt": { "type": "string" },
                    "parallel_count": { "type": "integer" }
                },
                "required": ["prompt"]
            }
        }),
        json!({
            "name": "run_cross_engine_agent",
            "description": "Delegate a sub-task to another CLI engine (enforces anti-hallucination ask-gate and depth <= 1).",
            "inputSchema": {
                "type": "object",
                "properties": {
                    "target_provider": { "type": "string" },
                    "user_request": { "type": "string" },
                    "task_prompt": { "type": "string" }
                },
                "required": ["target_provider", "user_request", "task_prompt"]
            }
        }),
    ]
}

/// Capability-checked MCP config injection for Antigravity ACP `session/new` & `session/load`.
pub fn antigravity_mcp_servers_value(
    mcp_url: Option<&str>,
    lease_token: Option<&str>,
    http_supported: bool,
) -> Value {
    if !http_supported {
        return json!([]);
    }
    match (mcp_url, lease_token) {
        (Some(url), Some(tok)) => json!([{
            "type": "http",
            "name": "gravity",
            "url": url,
            "headers": [{ "name": "Authorization", "value": format!("Bearer {}", tok) }],
        }]),
        _ => json!([]),
    }
}

/// Writes an isolated temporary `--mcp-config` JSON file for Claude Code when In-App MCP is enabled.
pub fn write_claude_mcp_config_temp(
    session_id: &str,
    mcp_url: &str,
    lease_token: &str,
) -> Result<PathBuf, String> {
    let safe: String = session_id
        .chars()
        .map(|c| if c.is_ascii_alphanumeric() || c == '_' || c == '-' { c } else { '_' })
        .collect();
    let path = std::env::temp_dir().join(format!("gravity_mcp_{}_{}.json", safe, std::process::id()));
    let cfg = json!({
        "mcpServers": {
            "gravity": {
                "type": "http",
                "url": mcp_url,
                "headers": {
                    "Authorization": format!("Bearer {}", lease_token),
                }
            }
        }
    });
    fs::write(&path, serde_json::to_string(&cfg).map_err(|e| e.to_string())?)
        .map_err(|e| e.to_string())?;
    Ok(path)
}

/// Builds `-c` config overrides for Codex `app-server` when HTTP MCP is supported.
pub fn codex_mcp_config_overrides(
    mcp_url: Option<&str>,
    lease_token: Option<&str>,
    http_supported: bool,
) -> Vec<String> {
    if !http_supported {
        return Vec::new();
    }
    let (Some(url), Some(tok)) = (mcp_url, lease_token) else {
        return Vec::new();
    };
    vec![
        format!("mcp_servers.gravity.url={}", serde_json::to_string(url).unwrap_or_default()),
        format!(
            "mcp_servers.gravity.http_headers.Authorization={}",
            serde_json::to_string(&format!("Bearer {}", tok)).unwrap_or_default()
        ),
    ]
}
