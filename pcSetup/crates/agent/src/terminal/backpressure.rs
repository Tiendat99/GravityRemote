use std::collections::VecDeque;
use std::time::{Duration, Instant};

pub const BACKLOG_CAP_BYTES: usize = 256 * 1024;
pub const PAUSE_HIGH_WATER_BYTES: usize = 200 * 1024;
pub const RESUME_LOW_WATER_BYTES: usize = 20 * 1024;
pub const STALL_RELEASE_SECS: u64 = 5;

#[derive(Debug, Clone)]
struct OutputSegment {
    seq: u64,
    data: Vec<u8>,
}

/// Credit-based PTY backpressure & bounded 256 KB ring buffer (`EC-93`):
/// - Keeps up to `256 KB` of seq-indexed output backlog
/// - Pauses PTY reading when unacked bytes exceed `200 KB`
/// - Resumes PTY reading once `ack(chars)` brings unacked bytes below `20 KB`
/// - Auto-releases if a stalled/disconnected client keeps the PTY paused for `> 5s`
#[derive(Debug)]
pub struct TerminalBackpressure {
    backlog: VecDeque<OutputSegment>,
    backlog_bytes: usize,
    next_seq: u64,
    acked_seq: u64,
    unacked_bytes: usize,
    paused: bool,
    paused_since: Option<Instant>,
    pub stall_releases: u64,
}

impl Default for TerminalBackpressure {
    fn default() -> Self {
        Self {
            backlog: VecDeque::new(),
            backlog_bytes: 0,
            next_seq: 1,
            acked_seq: 0,
            unacked_bytes: 0,
            paused: false,
            paused_since: None,
            stall_releases: 0,
        }
    }
}

impl TerminalBackpressure {
    pub fn push_output(&mut self, data: Vec<u8>, now: Instant) -> (u64, bool) {
        if data.is_empty() {
            return (self.latest_seq(), false);
        }
        let seq = self.next_seq;
        self.next_seq += 1;
        let len = data.len();

        self.backlog.push_back(OutputSegment { seq, data });
        self.backlog_bytes += len;
        while self.backlog_bytes > BACKLOG_CAP_BYTES {
            if let Some(old) = self.backlog.pop_front() {
                self.backlog_bytes = self.backlog_bytes.saturating_sub(old.data.len());
            } else {
                self.backlog_bytes = 0;
                break;
            }
        }

        self.unacked_bytes = self.unacked_bytes.saturating_add(len);
        let was_paused = self.paused;
        if self.unacked_bytes > PAUSE_HIGH_WATER_BYTES {
            self.paused = true;
            if self.paused_since.is_none() {
                self.paused_since = Some(now);
            }
        }
        (seq, !was_paused && self.paused)
    }

    pub fn ack(&mut self, chars: usize, ack_seq: Option<u64>) -> bool {
        if let Some(s) = ack_seq {
            if s > self.acked_seq {
                self.acked_seq = s;
            }
        }
        if chars > 0 {
            self.unacked_bytes = self.unacked_bytes.saturating_sub(chars);
        } else if ack_seq.is_some() {
            // Recompute unacked from segments strictly above acked_seq
            self.unacked_bytes = self
                .backlog
                .iter()
                .filter(|seg| seg.seq > self.acked_seq)
                .map(|seg| seg.data.len())
                .sum();
        }
        if self.paused && self.unacked_bytes < RESUME_LOW_WATER_BYTES {
            self.paused = false;
            self.paused_since = None;
            return true;
        }
        false
    }

    pub fn check_stall_release(&mut self, now: Instant) -> bool {
        if !self.paused {
            return false;
        }
        if let Some(since) = self.paused_since {
            if now.duration_since(since) >= Duration::from_secs(STALL_RELEASE_SECS) {
                self.paused = false;
                self.paused_since = None;
                self.unacked_bytes = 0;
                self.stall_releases += 1;
                return true;
            }
        }
        false
    }

    pub fn is_paused(&self) -> bool {
        self.paused
    }

    pub fn unacked_bytes(&self) -> usize {
        self.unacked_bytes
    }

    pub fn backlog_bytes(&self) -> usize {
        self.backlog_bytes
    }

    pub fn latest_seq(&self) -> u64 {
        self.next_seq.saturating_sub(1)
    }

    pub fn read_since(&self, since_seq: u64) -> (u64, String) {
        let mut combined = Vec::new();
        for seg in &self.backlog {
            if seg.seq > since_seq {
                combined.extend_from_slice(&seg.data);
            }
        }
        (
            self.latest_seq(),
            String::from_utf8_lossy(&combined).to_string(),
        )
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_credit_backpressure_watermarks_cap_and_stall_release() {
        let mut bp = TerminalBackpressure::default();
        let t0 = Instant::now();

        // Push 150 KB -> not paused yet
        let (_, newly) = bp.push_output(vec![b'a'; 150 * 1024], t0);
        assert!(!newly);
        assert!(!bp.is_paused());

        // Push another 60 KB -> unacked 210 KB (>200 KB) -> PAUSED
        let (_, newly2) = bp.push_output(vec![b'b'; 60 * 1024], t0);
        assert!(newly2);
        assert!(bp.is_paused());

        // Push another 80 KB -> backlog capped at <= 256 KB
        bp.push_output(vec![b'c'; 80 * 1024], t0);
        assert!(bp.backlog_bytes() <= BACKLOG_CAP_BYTES);

        // Partial ack leaves >= 20 KB -> remains paused
        let resumed = bp.ack(275 * 1024, None); // 290 KB - 275 KB = 15 KB (< 20 KB) -> Wait: let's test partial first!
        assert!(resumed);
        assert!(!bp.is_paused());

        // Re-pause and test partial ack staying paused
        bp.push_output(vec![b'd'; 205 * 1024], t0);
        assert!(bp.is_paused());
        assert!(!bp.ack(180 * 1024, None)); // still > 20 KB unacked
        assert!(bp.is_paused());

        // Stall auto-release after > 5s
        assert!(!bp.check_stall_release(t0 + Duration::from_secs(4)));
        assert!(bp.check_stall_release(t0 + Duration::from_secs(6)));
        assert!(!bp.is_paused());
        assert_eq!(bp.stall_releases, 1);
    }
}
