use chrono::Utc;
use rusqlite::{params, Connection};
use velox_domain::error::DomainError;
use velox_domain::model::task::TaskStatus;

pub const SCHEMA_VERSION: i64 = 2;
pub const MAX_LOGS_PER_TASK: i64 = 500;

pub fn status_to_str(status: TaskStatus) -> &'static str {
    match status {
        TaskStatus::Pending => "pending",
        TaskStatus::Running => "running",
        TaskStatus::BookingLocked => "booking_locked",
        TaskStatus::Paying => "paying",
        TaskStatus::Completed => "completed",
        TaskStatus::Failed => "failed",
        TaskStatus::Cancelled => "cancelled",
    }
}

pub fn parse_status(raw: &str) -> TaskStatus {
    match raw {
        "pending" => TaskStatus::Pending,
        "running" => TaskStatus::Running,
        "booking_locked" => TaskStatus::BookingLocked,
        "paying" => TaskStatus::Paying,
        "completed" => TaskStatus::Completed,
        "failed" => TaskStatus::Failed,
        "cancelled" => TaskStatus::Cancelled,
        _ => TaskStatus::Failed,
    }
}

pub fn init_schema(conn: &Connection) -> Result<(), DomainError> {
    let now = Utc::now().timestamp();
    conn.execute_batch(
        r#"
        PRAGMA journal_mode = WAL;
        PRAGMA busy_timeout = 5000;
        PRAGMA foreign_keys = ON;
        CREATE TABLE IF NOT EXISTS schema_migrations (
            version INTEGER PRIMARY KEY,
            applied_at_ts INTEGER NOT NULL
        );
        CREATE TABLE IF NOT EXISTS tasks (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            name TEXT NOT NULL,
            transport_mode TEXT NOT NULL,
            status TEXT NOT NULL,
            config_json TEXT NOT NULL,
            booking_hold_json TEXT,
            last_error TEXT,
            created_at_ts INTEGER NOT NULL,
            updated_at_ts INTEGER NOT NULL,
            content_hash TEXT
        );
        CREATE INDEX IF NOT EXISTS idx_tasks_content_hash ON tasks(content_hash);
        CREATE TABLE IF NOT EXISTS task_logs (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            task_id INTEGER NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
            ts INTEGER NOT NULL,
            level TEXT NOT NULL,
            message TEXT NOT NULL
        );
        CREATE INDEX IF NOT EXISTS idx_task_logs_task_id ON task_logs(task_id, id DESC);
        CREATE TABLE IF NOT EXISTS app_kv (
            key TEXT PRIMARY KEY,
            value TEXT NOT NULL,
            updated_at_ts INTEGER NOT NULL
        );
        "#,
    )
    .map_err(|e| DomainError::Protocol(format!("sqlite schema init failed: {e}")))?;
    // v2: task identity for idempotent creation. Additive, safe on old files.
    let has_hash = conn
        .prepare("PRAGMA table_info(tasks)")
        .and_then(|mut stmt| {
            let names = stmt
                .query_map([], |row| row.get::<_, String>(1))?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(names.iter().any(|n| n == "content_hash"))
        })
        .map_err(|e| DomainError::Protocol(format!("sqlite schema probe failed: {e}")))?;
    if !has_hash {
        conn.execute("ALTER TABLE tasks ADD COLUMN content_hash TEXT", [])
            .map_err(|e| DomainError::Protocol(format!("sqlite v2 migration failed: {e}")))?;
        conn.execute(
            "CREATE INDEX IF NOT EXISTS idx_tasks_content_hash ON tasks(content_hash)",
            [],
        )
        .map_err(|e| DomainError::Protocol(format!("sqlite v2 index failed: {e}")))?;
    }
    conn.execute(
        "INSERT OR IGNORE INTO schema_migrations (version, applied_at_ts) VALUES (?1, ?2)",
        params![SCHEMA_VERSION, now],
    )
    .map_err(|e| DomainError::Protocol(format!("sqlite migration insert failed: {e}")))?;
    Ok(())
}

pub fn recover_stale_tasks(conn: &Connection) -> Result<(), DomainError> {
    let now = Utc::now().timestamp();
    conn.execute(
        "UPDATE tasks SET status = ?1, last_error = NULL, updated_at_ts = ?2
         WHERE status = ?3 AND booking_hold_json IS NULL",
        params![
            status_to_str(TaskStatus::Pending),
            now,
            status_to_str(TaskStatus::Running),
        ],
    )
    .map_err(|e| DomainError::Protocol(format!("recover_stale_tasks pending failed: {e}")))?;
    conn.execute(
        "UPDATE tasks SET status = ?1, updated_at_ts = ?2
         WHERE status IN (?3, ?4) AND booking_hold_json IS NOT NULL",
        params![
            status_to_str(TaskStatus::BookingLocked),
            now,
            status_to_str(TaskStatus::Running),
            status_to_str(TaskStatus::Paying),
        ],
    )
    .map_err(|e| DomainError::Protocol(format!("recover_stale_tasks locked failed: {e}")))?;
    Ok(())
}
