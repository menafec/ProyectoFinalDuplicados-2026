#![forbid(unsafe_code)]

use serde::Deserialize;
use serde_json::json;
use std::io::{self, BufRead, Write};

use duplicados_engine::{move_selected, scan, MoveRequest};

const MAX_REQUEST_BYTES: u64 = 32 * 1024 * 1024;

fn read_request(reader: impl BufRead) -> Result<String, String> {
    let mut line = String::new();
    reader.take(MAX_REQUEST_BYTES + 1).read_line(&mut line).map_err(|e| e.to_string())?;
    if line.len() as u64 > MAX_REQUEST_BYTES { return Err("Solicitud demasiado grande (máximo 32 MiB)".into()); }
    if line.trim().is_empty() { return Err("Solicitud vacía".into()); }
    Ok(line)
}

#[derive(Deserialize)]
#[serde(tag = "command", rename_all = "snake_case")]
enum Request {
    Scan { path: String, threads: Option<usize> },
    Move(MoveRequest),
}

fn emit(value: serde_json::Value) {
    let stdout = io::stdout();
    let mut out = stdout.lock();
    let _ = writeln!(out, "{value}");
    let _ = out.flush();
}

fn run() -> Result<(), String> {
    // One request per process. stdout is reserved exclusively for JSON lines.
    let line = read_request(io::stdin().lock())?;
    let request: Request = serde_json::from_str(&line).map_err(|e| format!("Solicitud inválida: {e}"))?;
    match request {
        Request::Scan { path, threads } => {
            let report = scan(&path, threads.unwrap_or(4), |phase, done, total| {
                emit(json!({"type":"progress", "phase":phase, "done":done, "total":total}));
            })?;
            emit(json!({"type":"result", "report":report}));
        }
        Request::Move(request) => {
            let result = move_selected(request)?;
            emit(json!({"type":"moved", "result":result}));
        }
    }
    Ok(())
}

fn main() {
    if let Err(message) = run() {
        emit(json!({"type":"error", "message":message}));
        std::process::exit(1);
    }
}

#[cfg(test)]
mod protocol_tests {
    use super::*;

    #[test]
    fn rejects_empty_request() { assert!(read_request(io::Cursor::new(b"\n")).is_err()); }

    #[test]
    fn reads_only_first_request_line() {
        assert_eq!(read_request(io::Cursor::new(b"{}\nignored\n")).unwrap(), "{}\n");
    }

    #[test]
    fn rejects_oversized_input_without_reading_forever() {
        let input = io::BufReader::new(io::repeat(b'x'));
        assert!(read_request(input).unwrap_err().contains("demasiado grande"));
    }
}
