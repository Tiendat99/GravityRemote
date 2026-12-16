use std::time::{Duration, Instant};

use serde_json::{json, Value};

/// Coalesces high-frequency streaming deltas (`text_delta`, `thought_delta` at 16ms;
/// `output_delta` / tool output preview at 50ms) before broadcasting over WS/Iroh (EC-83).
/// Any structural event (`tool_call`, `approval_required`, `turn_complete`, etc.) triggers an
/// immediate ordered flush so causal ordering is never violated.
pub struct DeltaCoalescer {
    text_window: Duration,
    output_window: Duration,
    thought_buf: String,
    text_buf: String,
    delta_opened_at: Option<Instant>,
    output_buf: Option<(String, String)>, // (call_id, chunk)
    output_opened_at: Option<Instant>,
}

impl Default for DeltaCoalescer {
    fn default() -> Self {
        Self::new(Duration::from_millis(16), Duration::from_millis(50))
    }
}

impl DeltaCoalescer {
    pub fn new(text_window: Duration, output_window: Duration) -> Self {
        Self {
            text_window,
            output_window,
            thought_buf: String::new(),
            text_buf: String::new(),
            delta_opened_at: None,
            output_buf: None,
            output_opened_at: None,
        }
    }

    pub fn is_empty(&self) -> bool {
        self.thought_buf.is_empty() && self.text_buf.is_empty() && self.output_buf.is_none()
    }

    /// Pushes a raw event into the coalescer. Returns zero or more events ready to emit now.
    pub fn push(&mut self, event: Value, now: Instant) -> Vec<Value> {
        let kind = event.get("type").and_then(|v| v.as_str()).unwrap_or("");
        match kind {
            "thought_delta" => {
                if let Some(t) = event.get("text").and_then(|v| v.as_str()) {
                    if !t.is_empty() {
                        if self.delta_opened_at.is_none() {
                            self.delta_opened_at = Some(now);
                        }
                        self.thought_buf.push_str(t);
                    }
                }
                self.flush_due(now)
            }
            "text_delta" => {
                // Flush pending thought before appending text if thought was buffered, or emit in order
                if let Some(t) = event.get("text").and_then(|v| v.as_str()) {
                    if !t.is_empty() {
                        if self.delta_opened_at.is_none() {
                            self.delta_opened_at = Some(now);
                        }
                        self.text_buf.push_str(t);
                    }
                }
                self.flush_due(now)
            }
            "output_delta" => {
                let call_id = event
                    .get("call_id")
                    .and_then(|v| v.as_str())
                    .unwrap_or("")
                    .to_string();
                let chunk = event
                    .get("text")
                    .or_else(|| event.get("chunk"))
                    .and_then(|v| v.as_str())
                    .unwrap_or("");
                if !chunk.is_empty() {
                    let mut out = Vec::new();
                    if let Some((ref cur_id, _)) = self.output_buf {
                        if cur_id != &call_id {
                            out.extend(self.flush_output());
                        }
                    }
                    match &mut self.output_buf {
                        Some((_, existing)) => existing.push_str(chunk),
                        None => {
                            self.output_buf = Some((call_id, chunk.to_string()));
                            self.output_opened_at = Some(now);
                        }
                    }
                    out.extend(self.flush_due(now));
                    return out;
                }
                self.flush_due(now)
            }
            _ => {
                // Structural event: flush all buffered deltas first to maintain strict causal order.
                let mut out = self.flush_all();
                out.push(event);
                out
            }
        }
    }

    pub fn flush_due(&mut self, now: Instant) -> Vec<Value> {
        let mut out = Vec::new();
        if let Some(opened) = self.delta_opened_at {
            if now.saturating_duration_since(opened) >= self.text_window {
                out.extend(self.flush_text_and_thought());
            }
        }
        if let Some(opened) = self.output_opened_at {
            if now.saturating_duration_since(opened) >= self.output_window {
                out.extend(self.flush_output());
            }
        }
        out
    }

    pub fn next_flush_deadline(&self) -> Option<Instant> {
        let d1 = self.delta_opened_at.map(|t| t + self.text_window);
        let d2 = self.output_opened_at.map(|t| t + self.output_window);
        match (d1, d2) {
            (Some(a), Some(b)) => Some(a.min(b)),
            (Some(a), None) => Some(a),
            (None, Some(b)) => Some(b),
            (None, None) => None,
        }
    }

    pub fn flush_all(&mut self) -> Vec<Value> {
        let mut out = self.flush_text_and_thought();
        out.extend(self.flush_output());
        out
    }

    fn flush_text_and_thought(&mut self) -> Vec<Value> {
        let mut out = Vec::new();
        if !self.thought_buf.is_empty() {
            out.push(json!({
                "type": "thought_delta",
                "text": std::mem::take(&mut self.thought_buf),
            }));
        }
        if !self.text_buf.is_empty() {
            out.push(json!({
                "type": "text_delta",
                "text": std::mem::take(&mut self.text_buf),
            }));
        }
        self.delta_opened_at = None;
        out
    }

    fn flush_output(&mut self) -> Vec<Value> {
        self.output_opened_at = None;
        if let Some((call_id, text)) = self.output_buf.take() {
            vec![json!({
                "type": "output_delta",
                "call_id": call_id,
                "text": text,
            })]
        } else {
            Vec::new()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_ec83_delta_coalescer_16ms_50ms_and_structural_flush() {
        let mut c = DeltaCoalescer::new(Duration::from_millis(16), Duration::from_millis(50));
        let t0 = Instant::now();

        // 500 rapid text chunks within 10ms should coalesce into 0 emissions until 16ms or structural event
        for i in 0..50 {
            let emitted = c.push(json!({"type": "text_delta", "text": format!("w{} ", i)}), t0 + Duration::from_millis(5));
            assert!(emitted.is_empty());
        }

        // At +22ms (17ms after first delta at +5ms), flush_due emits 1 coalesced text_delta
        let flushed = c.flush_due(t0 + Duration::from_millis(22));
        assert_eq!(flushed.len(), 1);
        assert_eq!(flushed[0]["type"], "text_delta");
        assert!(flushed[0]["text"].as_str().unwrap().contains("w0 w1 "));

        // Output delta buffered for 50ms, then structural event flushes immediately in order
        let t1 = t0 + Duration::from_millis(20);
        assert!(c.push(json!({"type": "output_delta", "call_id": "c1", "text": "line1\n"}), t1).is_empty());
        assert!(c.push(json!({"type": "output_delta", "call_id": "c1", "text": "line2\n"}), t1 + Duration::from_millis(10)).is_empty());
        assert!(c.push(json!({"type": "text_delta", "text": "done"}), t1 + Duration::from_millis(12)).is_empty());

        let ordered = c.push(json!({"type": "turn_complete", "finish_reason": "stop"}), t1 + Duration::from_millis(15));
        assert_eq!(ordered.len(), 3);
        assert_eq!(ordered[0]["type"], "text_delta");
        assert_eq!(ordered[1]["type"], "output_delta");
        assert_eq!(ordered[1]["text"], "line1\nline2\n");
        assert_eq!(ordered[2]["type"], "turn_complete");
        assert!(c.is_empty());
    }
}
