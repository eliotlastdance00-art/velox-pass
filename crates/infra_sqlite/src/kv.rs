use chrono::Utc;
use rusqlite::{params, Connection, OptionalExtension};
use serde::{Deserialize, Serialize};
use velox_domain::error::DomainError;
use velox_domain::model::task::LogLevel;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TaskLogEntry {
    pub id: i64,
    pub task_id: i64,
    pub ts: i64,
    pub level: LogLevel,
    pub message: String,
}

pub fn log_level_to_str(level: LogLevel) -> &'static str {
    match level {
        LogLevel::Info => "INFO",
        LogLevel::Warn => "WARN",
        LogLevel::Error => "ERROR",
    }
}

pub fn parse_log_level(raw: &str) -> LogLevel {
    match raw {
        "WARN" => LogLevel::Warn,
        "ERROR" => LogLevel::Error,
        _ => LogLevel::Info,
    }
}

pub fn query_logs(
    conn: &Connection,
    task_id: i64,
    limit: usize,
) -> Result<Vec<TaskLogEntry>, DomainError> {
    let mut stmt = conn
        .prepare(
            "SELECT id, task_id, ts, level, message
             FROM task_logs WHERE task_id = ?1 ORDER BY id DESC LIMIT ?2",
        )
        .map_err(|e| DomainError::Protocol(format!("get_logs prepare failed: {e}")))?;

    let rows = stmt
        .query_map(params![task_id, limit as i64], |row| {
            Ok(TaskLogEntry {
                id: row.get(0)?,
                task_id: row.get(1)?,
                ts: row.get(2)?,
                level: parse_log_level(&row.get::<_, String>(3)?),
                message: row.get(4)?,
            })
        })
        .map_err(|e| DomainError::Protocol(format!("get_logs query failed: {e}")))?;

    let mut out = Vec::new();
    for row in rows {
        out.push(row.map_err(|e| DomainError::Protocol(format!("get_logs row failed: {e}")))?);
    }
    Ok(out)
}

pub fn query_kv(conn: &Connection, key: &str) -> Result<Option<String>, DomainError> {
    let mut stmt = conn
        .prepare("SELECT value FROM app_kv WHERE key = ?1")
        .map_err(|e| DomainError::Protocol(format!("get_kv prepare failed: {e}")))?;
    stmt.query_row(params![key], |row| row.get::<_, String>(0))
        .optional()
        .map_err(|e| DomainError::Protocol(format!("get_kv query failed: {e}")))
}

pub fn upsert_kv(conn: &Connection, key: &str, value: &str) -> Result<(), DomainError> {
    let now = Utc::now().timestamp();
    conn.execute(
        "INSERT INTO app_kv (key, value, updated_at_ts)
         VALUES (?1, ?2, ?3)
         ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at_ts = excluded.updated_at_ts",
        params![key, value, now],
    )
    .map_err(|e| DomainError::Protocol(format!("set_kv failed: {e}")))?;
    Ok(())
}

pub fn remove_kv(conn: &Connection, key: &str) -> Result<(), DomainError> {
    conn.execute("DELETE FROM app_kv WHERE key = ?1", params![key])
        .map_err(|e| DomainError::Protocol(format!("delete_kv failed: {e}")))?;
    Ok(())
}
