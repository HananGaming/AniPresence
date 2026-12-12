//! Discord IPC (Rich Presence) protocol primitives.
//!
//! The transport (a local socket) lives in the platform layer; this module
//! encodes and decodes the frames and JSON payloads so the protocol is
//! testable without Discord running.
//!
//! Frame layout: little-endian `u32` opcode, little-endian `u32` payload
//! length, UTF-8 JSON payload.

/// Maximum accepted payload size (Discord frames are far smaller).
pub const MAX_PAYLOAD_BYTES: usize = 1 << 20;

pub const OP_HANDSHAKE: u32 = 0;
pub const OP_FRAME: u32 = 1;
pub const OP_CLOSE: u32 = 2;
pub const OP_PING: u32 = 3;
pub const OP_PONG: u32 = 4;

/// One decoded IPC frame.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Frame {
    pub op: u32,
    pub payload: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum FrameError {
    /// Not enough bytes for a complete frame.
    Incomplete,
    /// The declared payload length exceeds [MAX_PAYLOAD_BYTES].
    TooLarge,
    /// The payload is not valid UTF-8.
    InvalidUtf8,
}

/// Encodes a frame with the given opcode and payload.
pub fn encode_frame(op: u32, payload: &str) -> Vec<u8> {
    let payload = payload.as_bytes();
    let mut frame = Vec::with_capacity(8 + payload.len());
    frame.extend_from_slice(&op.to_le_bytes());
    frame.extend_from_slice(&(payload.len() as u32).to_le_bytes());
    frame.extend_from_slice(payload);
    frame
}

/// Decodes the first complete frame in `bytes`, returning it and the number
/// of bytes consumed so callers can parse a stream incrementally.
pub fn decode_frame(bytes: &[u8]) -> Result<Option<(Frame, usize)>, FrameError> {
    if bytes.len() < 8 {
        return Ok(None);
    }
    let op = u32::from_le_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]);
    let length = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]) as usize;
    if length > MAX_PAYLOAD_BYTES {
        return Err(FrameError::TooLarge);
    }
    let total = 8 + length;
    if bytes.len() < total {
        return Ok(None);
    }
    let payload = std::str::from_utf8(&bytes[8..total]).map_err(|_| FrameError::InvalidUtf8)?;
    Ok(Some((
        Frame {
            op,
            payload: payload.to_owned(),
        },
        total,
    )))
}

/// Handshake payload sent right after connecting.
pub fn handshake_payload(client_id: &str) -> String {
    format!("{{\"v\":1,\"client_id\":\"{}\"}}", escape_json(client_id))
}

/// Activity content for `SET_ACTIVITY`.
#[derive(Debug, Clone, PartialEq, Eq, Default)]
pub struct DiscordActivity {
    pub details: String,
    pub state: Option<String>,
    pub large_text: Option<String>,
    pub start_timestamp: Option<i64>,
}

/// Builds a `SET_ACTIVITY` frame payload.
///
/// `pid` is the process id reported to Discord (the Android app process) and
/// `nonce` a unique request id.
pub fn set_activity_payload(activity: &DiscordActivity, pid: u32, nonce: &str) -> String {
    let mut fields = vec![
        format!("\"details\":\"{}\"", escape_json(&activity.details)),
        "\"type\":0".to_owned(),
    ];
    if let Some(state) = &activity.state {
        fields.push(format!("\"state\":\"{}\"", escape_json(state)));
    }
    if let Some(timestamp) = activity.start_timestamp {
        fields.push(format!("\"timestamps\":{{\"start\":{timestamp}}}"));
    }
    let large_text = activity.large_text.as_deref().unwrap_or("AniPresence");
    fields.push(format!(
        "\"assets\":{{\"large_image\":\"anipresence\",\"large_text\":\"{}\"}}",
        escape_json(large_text)
    ));
    let activity_json = format!("{{{}}}", fields.join(","));
    format!(
        "{{\"cmd\":\"SET_ACTIVITY\",\"args\":{{\"pid\":{pid},\"activity\":{activity_json}}},\"nonce\":\"{}\"}}",
        escape_json(nonce)
    )
}

/// Builds a `SET_ACTIVITY` payload that clears the current activity.
pub fn clear_activity_payload(pid: u32, nonce: &str) -> String {
    format!(
        "{{\"cmd\":\"SET_ACTIVITY\",\"args\":{{\"pid\":{pid},\"activity\":null}},\"nonce\":\"{}\"}}",
        escape_json(nonce)
    )
}

/// True when a frame payload is Discord's `READY` dispatch.
pub fn is_ready_payload(payload: &str) -> bool {
    payload.contains("\"evt\"") && payload.contains("\"READY\"")
}

/// Minimal JSON string escaping (quotes, backslashes and control characters).
fn escape_json(value: &str) -> String {
    let mut escaped = String::with_capacity(value.len());
    for ch in value.chars() {
        match ch {
            '"' => escaped.push_str("\\\""),
            '\\' => escaped.push_str("\\\\"),
            '\n' => escaped.push_str("\\n"),
            '\r' => escaped.push_str("\\r"),
            '\t' => escaped.push_str("\\t"),
            ch if (ch as u32) < 0x20 => {
                escaped.push_str(&format!("\\u{:04x}", ch as u32));
            }
            ch => escaped.push(ch),
        }
    }
    escaped
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn frames_round_trip() {
        let encoded = encode_frame(OP_FRAME, "{\"cmd\":\"SET_ACTIVITY\"}");
        let (frame, consumed) = decode_frame(&encoded).unwrap().unwrap();
        assert_eq!(consumed, encoded.len());
        assert_eq!(frame.op, OP_FRAME);
        assert_eq!(frame.payload, "{\"cmd\":\"SET_ACTIVITY\"}");
    }

    #[test]
    fn incomplete_frames_are_reported_as_none() {
        let encoded = encode_frame(OP_FRAME, "hello");
        for length in 0..encoded.len() {
            assert_eq!(decode_frame(&encoded[..length]).unwrap(), None);
        }
    }

    #[test]
    fn stream_parsing_consumes_one_frame() {
        let mut stream = encode_frame(OP_PING, "a");
        stream.extend(encode_frame(OP_PONG, "b"));
        let (first, consumed) = decode_frame(&stream).unwrap().unwrap();
        assert_eq!(first.op, OP_PING);
        let (second, _) = decode_frame(&stream[consumed..]).unwrap().unwrap();
        assert_eq!(second.payload, "b");
    }

    #[test]
    fn oversized_frames_are_rejected() {
        let mut bytes = Vec::new();
        bytes.extend_from_slice(&OP_FRAME.to_le_bytes());
        bytes.extend_from_slice(&((MAX_PAYLOAD_BYTES as u32) + 1).to_le_bytes());
        assert_eq!(decode_frame(&bytes), Err(FrameError::TooLarge));
    }

    #[test]
    fn handshake_payload_is_valid_json_shape() {
        assert_eq!(
            handshake_payload("123"),
            "{\"v\":1,\"client_id\":\"123\"}"
        );
    }

    #[test]
    fn activity_payload_escapes_strings() {
        let activity = DiscordActivity {
            details: "Title \"quoted\"".to_owned(),
            state: Some("Episode 1".to_owned()),
            large_text: Some("AniPresence".to_owned()),
            start_timestamp: Some(1_700_000_000),
        };
        let payload = set_activity_payload(&activity, 42, "nonce-1");
        assert!(payload.contains("\"pid\":42"));
        assert!(payload.contains("Title \\\"quoted\\\""));
        assert!(payload.contains("\"timestamps\":{\"start\":1700000000}"));
        assert!(payload.contains("\"nonce\":\"nonce-1\""));
    }

    #[test]
    fn ready_detection() {
        assert!(is_ready_payload(
            "{\"cmd\":\"DISPATCH\",\"evt\":\"READY\",\"data\":{}}"
        ));
        assert!(!is_ready_payload("{\"cmd\":\"SET_ACTIVITY\"}"));
    }

    #[test]
    fn clear_payload_has_null_activity() {
        let payload = clear_activity_payload(7, "nonce-2");
        assert!(payload.contains("\"pid\":7"));
        assert!(payload.contains("\"activity\":null"));
    }
}
