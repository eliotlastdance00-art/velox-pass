use std::path::Path;
use std::sync::Arc;

use async_trait::async_trait;
use chrono::Utc;
use parking_lot::Mutex;
use rusqlite::{params, Connection, OptionalExtension};
use serde::{Deserialize, Serialize};
use velox_domain::error::DomainError;
use velox_domain::model::task::{LogLevel, SniperTask, SniperTaskConfig, TaskStatus};
use velox_domain::model::ticket::BookingHold;
use velox_domain::ports::TaskRepository;

const SCHEMA_VERSION: i64 = 1;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct TaskLogEntry {
    pub id: i64,
    pub task_id: i64,
    pub ts: i64,
    pub level: LogLevel,
    pub message: String,
}

fn status_to_str(status: TaskStatus) -> &'static str {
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

fn parse_status(raw: &str) -> TaskStatus {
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

fn log_level_to_str(level: LogLevel) -> &'static str {
    match level {
        LogLevel::Info => "INFO",
        LogLevel::Warn => "WARN",
        LogLevel::Error => "ERROR",
    }
}

fn parse_log_level(raw: &str) -> LogLevel {
    match raw {
        "WARN" => LogLevel::Warn,
        "ERROR" => LogLevel::Error,
        _ => LogLevel::Info,
    }
}

/// Persistent SQLite repository backed by `parking_lot::Mutex` (never poisons)
/// and non-blocking `tokio::task::spawn_blocking` execution on async paths.
#[derive(Clone)]
pub struct SqliteTaskRepository {
    conn: Arc<Mutex<Connection>>,
}

impl SqliteTaskRepository {
    pub fn open(path: &Path) -> Result<Self, DomainError> {
        let conn = Connection::open(path)
            .map_err(|e| DomainError::Protocol(format!("sqlite open failed: {e}")))?;
        let repo = Self {
            conn: Arc::new(Mutex::new(conn)),
        };
        repo.init_schema()?;
        repo.recover_stale_tasks()?;
        Ok(repo)
    }

    pub fn open_in_memory() -> Result<Self, DomainError> {
        let conn = Connection::open_in_memory()
            .map_err(|e| DomainError::Protocol(format!("sqlite memory open failed: {e}")))?;
        let repo = Self {
            conn: Arc::new(Mutex::new(conn)),
        };
        repo.init_schema()?;
        Ok(repo)
    }

    async fn run_blocking<F, R>(&self, op: F) -> Result<R, DomainError>
    where
        F: FnOnce(&Connection) -> Result<R, DomainError> + Send + 'static,
        R: Send + 'static,
    {
        let conn = Arc::clone(&self.conn);
        tokio::task::spawn_blocking(move || {
            let guard = conn.lock();
            op(&guard)
        })
        .await
        .map_err(|e| DomainError::Internal(format!("sqlite worker join failed: {e}")))?
    }

    fn init_schema(&self) -> Result<(), DomainError> {
        let now = Utc::now().timestamp();
        let conn = self.conn.lock();
        conn.execute_batch(
            r#"
            PRAGMA journal_mode = WAL;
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
                updated_at_ts INTEGER NOT NULL
            );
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
        conn.execute(
            "INSERT OR IGNORE INTO schema_migrations (version, applied_at_ts) VALUES (?1, ?2)",
            params![SCHEMA_VERSION, now],
        )
        .map_err(|e| DomainError::Protocol(format!("sqlite migration insert failed: {e}")))?;
        Ok(())
    }

    pub fn schema_version(&self) -> Result<i64, DomainError> {
        let conn = self.conn.lock();
        let version: Option<i64> = conn
            .query_row("SELECT MAX(version) FROM schema_migrations", [], |row| {
                row.get(0)
            })
            .map_err(|e| DomainError::Protocol(format!("schema_version query failed: {e}")))?;
        Ok(version.unwrap_or(0))
    }

    pub fn recover_stale_tasks(&self) -> Result<(), DomainError> {
        let now = Utc::now().timestamp();
        let conn = self.conn.lock();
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

    pub fn retry_task(&self, task_id: i64) -> Result<bool, DomainError> {
        let now = Utc::now().timestamp();
        let conn = self.conn.lock();
        let updated = conn
            .execute(
                "UPDATE tasks
                 SET status = ?1,
                     booking_hold_json = NULL,
                     last_error = NULL,
                     updated_at_ts = ?2
                 WHERE id = ?3 AND status IN (?4, ?5, ?6)",
                params![
                    status_to_str(TaskStatus::Pending),
                    now,
                    task_id,
                    status_to_str(TaskStatus::Failed),
                    status_to_str(TaskStatus::Cancelled),
                    status_to_str(TaskStatus::BookingLocked),
                ],
            )
            .map_err(|e| DomainError::Protocol(format!("retry_task failed: {e}")))?;
        Ok(updated == 1)
    }

    pub fn delete_task(&self, task_id: i64) -> Result<bool, DomainError> {
        let conn = self.conn.lock();
        let deleted = conn
            .execute(
                "DELETE FROM tasks WHERE id = ?1 AND status NOT IN (?2, ?3)",
                params![
                    task_id,
                    status_to_str(TaskStatus::Running),
                    status_to_str(TaskStatus::Paying),
                ],
            )
            .map_err(|e| DomainError::Protocol(format!("delete_task failed: {e}")))?;
        Ok(deleted == 1)
    }

    pub fn get_logs(&self, task_id: i64, limit: usize) -> Result<Vec<TaskLogEntry>, DomainError> {
        let conn = self.conn.lock();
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

    pub fn get_kv(&self, key: &str) -> Result<Option<String>, DomainError> {
        let conn = self.conn.lock();
        let mut stmt = conn
            .prepare("SELECT value FROM app_kv WHERE key = ?1")
            .map_err(|e| DomainError::Protocol(format!("get_kv prepare failed: {e}")))?;
        stmt.query_row(params![key], |row| row.get::<_, String>(0))
            .optional()
            .map_err(|e| DomainError::Protocol(format!("get_kv query failed: {e}")))
    }

    pub fn set_kv(&self, key: &str, value: &str) -> Result<(), DomainError> {
        let now = Utc::now().timestamp();
        let conn = self.conn.lock();
        conn.execute(
            "INSERT INTO app_kv (key, value, updated_at_ts)
             VALUES (?1, ?2, ?3)
             ON CONFLICT(key) DO UPDATE SET value = excluded.value, updated_at_ts = excluded.updated_at_ts",
            params![key, value, now],
        )
        .map_err(|e| DomainError::Protocol(format!("set_kv failed: {e}")))?;
        Ok(())
    }

    pub fn delete_kv(&self, key: &str) -> Result<(), DomainError> {
        let conn = self.conn.lock();
        conn.execute("DELETE FROM app_kv WHERE key = ?1", params![key])
            .map_err(|e| DomainError::Protocol(format!("delete_kv failed: {e}")))?;
        Ok(())
    }

    fn decode_task_row(row: &rusqlite::Row<'_>) -> rusqlite::Result<SniperTask> {
        let status_str: String = row.get(2)?;
        let config_json: String = row.get(3)?;
        let hold_json: Option<String> = row.get(4)?;

        let config: SniperTaskConfig = serde_json::from_str(&config_json).map_err(|e| {
            rusqlite::Error::FromSqlConversionFailure(3, rusqlite::types::Type::Text, Box::new(e))
        })?;
        let booking_hold: Option<BookingHold> = hold_json
            .as_deref()
            .map(serde_json::from_str)
            .transpose()
            .map_err(|e| {
                rusqlite::Error::FromSqlConversionFailure(
                    4,
                    rusqlite::types::Type::Text,
                    Box::new(e),
                )
            })?;

        Ok(SniperTask {
            id: row.get(0)?,
            name: row.get(1)?,
            status: parse_status(&status_str),
            config,
            booking_hold,
            last_error: row.get(5)?,
            created_at_ts: row.get(6)?,
            updated_at_ts: row.get(7)?,
        })
    }
}

#[async_trait]
impl TaskRepository for SqliteTaskRepository {
    async fn create_task(
        &self,
        name: &str,
        config: &SniperTaskConfig,
    ) -> Result<SniperTask, DomainError> {
        let name_owned = name.to_string();
        let cfg_owned = config.clone();
        self.run_blocking(move |conn| {
            let now = Utc::now().timestamp();
            let cfg_json = serde_json::to_string(&cfg_owned)
                .map_err(|e| DomainError::Protocol(format!("config serialize failed: {e}")))?;
            conn.execute(
                "INSERT INTO tasks (name, transport_mode, status, config_json, created_at_ts, updated_at_ts)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6)",
                params![
                    name_owned,
                    cfg_owned.mode.as_str(),
                    status_to_str(TaskStatus::Pending),
                    cfg_json,
                    now,
                    now
                ],
            )
            .map_err(|e| DomainError::Protocol(format!("create_task failed: {e}")))?;
            let id = conn.last_insert_rowid();
            Ok(SniperTask {
                id,
                name: name_owned,
                status: TaskStatus::Pending,
                config: cfg_owned,
                booking_hold: None,
                last_error: None,
                created_at_ts: now,
                updated_at_ts: now,
            })
        })
        .await
    }

    async fn get_task(&self, task_id: i64) -> Result<Option<SniperTask>, DomainError> {
        self.run_blocking(move |conn| {
            let mut stmt = conn
                .prepare(
                    "SELECT id, name, status, config_json, booking_hold_json, last_error, created_at_ts, updated_at_ts
                     FROM tasks WHERE id = ?1",
                )
                .map_err(|e| DomainError::Protocol(format!("get_task prepare failed: {e}")))?;
            stmt.query_row(params![task_id], Self::decode_task_row)
                .optional()
                .map_err(|e| DomainError::Protocol(format!("get_task query failed: {e}")))
        })
        .await
    }

    async fn list_tasks(&self) -> Result<Vec<SniperTask>, DomainError> {
        self.run_blocking(|conn| {
            let mut stmt = conn
                .prepare(
                    "SELECT id, name, status, config_json, booking_hold_json, last_error, created_at_ts, updated_at_ts
                     FROM tasks ORDER BY id DESC",
                )
                .map_err(|e| DomainError::Protocol(format!("list_tasks prepare failed: {e}")))?;
            let rows = stmt
                .query_map([], Self::decode_task_row)
                .map_err(|e| DomainError::Protocol(format!("list_tasks query failed: {e}")))?;
            let mut out = Vec::new();
            for row in rows {
                out.push(
                    row.map_err(|e| DomainError::Protocol(format!("list_tasks row failed: {e}")))?,
                );
            }
            Ok(out)
        })
        .await
    }

    async fn claim_for_execution(&self, task_id: i64) -> Result<bool, DomainError> {
        self.run_blocking(move |conn| {
            let now = Utc::now().timestamp();
            let updated = conn
                .execute(
                    "UPDATE tasks SET status = ?1, updated_at_ts = ?2
                     WHERE id = ?3 AND status = ?4",
                    params![
                        status_to_str(TaskStatus::Running),
                        now,
                        task_id,
                        status_to_str(TaskStatus::Pending),
                    ],
                )
                .map_err(|e| DomainError::Protocol(format!("claim_for_execution failed: {e}")))?;
            Ok(updated == 1)
        })
        .await
    }

    async fn mark_booking_locked(
        &self,
        task_id: i64,
        hold: &BookingHold,
    ) -> Result<(), DomainError> {
        let hold_owned = hold.clone();
        self.run_blocking(move |conn| {
            let now = Utc::now().timestamp();
            let hold_json = serde_json::to_string(&hold_owned)
                .map_err(|e| DomainError::Protocol(format!("hold serialize failed: {e}")))?;
            conn.execute(
                "UPDATE tasks
                 SET status = ?1, booking_hold_json = ?2, last_error = NULL, updated_at_ts = ?3
                 WHERE id = ?4 AND status = ?5",
                params![
                    status_to_str(TaskStatus::BookingLocked),
                    hold_json,
                    now,
                    task_id,
                    status_to_str(TaskStatus::Running),
                ],
            )
            .map_err(|e| DomainError::Protocol(format!("mark_booking_locked failed: {e}")))?;
            Ok(())
        })
        .await
    }

    async fn mark_paying(&self, task_id: i64) -> Result<bool, DomainError> {
        self.run_blocking(move |conn| {
            let now = Utc::now().timestamp();
            let updated = conn
                .execute(
                    "UPDATE tasks SET status = ?1, updated_at_ts = ?2 WHERE id = ?3 AND status = ?4",
                    params![
                        status_to_str(TaskStatus::Paying),
                        now,
                        task_id,
                        status_to_str(TaskStatus::BookingLocked),
                    ],
                )
                .map_err(|e| DomainError::Protocol(format!("mark_paying failed: {e}")))?;
            Ok(updated == 1)
        })
        .await
    }

    async fn mark_completed(&self, task_id: i64) -> Result<(), DomainError> {
        self.run_blocking(move |conn| {
            let now = Utc::now().timestamp();
            conn.execute(
                "UPDATE tasks SET status = ?1, last_error = NULL, updated_at_ts = ?2 WHERE id = ?3",
                params![status_to_str(TaskStatus::Completed), now, task_id],
            )
            .map_err(|e| DomainError::Protocol(format!("mark_completed failed: {e}")))?;
            Ok(())
        })
        .await
    }

    async fn mark_failed(&self, task_id: i64, reason: &str) -> Result<(), DomainError> {
        let reason_owned = reason.to_string();
        self.run_blocking(move |conn| {
            let now = Utc::now().timestamp();
            conn.execute(
                "UPDATE tasks SET status = ?1, last_error = ?2, updated_at_ts = ?3 WHERE id = ?4",
                params![
                    status_to_str(TaskStatus::Failed),
                    reason_owned,
                    now,
                    task_id
                ],
            )
            .map_err(|e| DomainError::Protocol(format!("mark_failed failed: {e}")))?;
            Ok(())
        })
        .await
    }

    async fn mark_cancelled(&self, task_id: i64) -> Result<(), DomainError> {
        self.run_blocking(move |conn| {
            let now = Utc::now().timestamp();
            conn.execute(
                "UPDATE tasks SET status = ?1, updated_at_ts = ?2
                 WHERE id = ?3 AND status IN (?4, ?5)",
                params![
                    status_to_str(TaskStatus::Cancelled),
                    now,
                    task_id,
                    status_to_str(TaskStatus::Pending),
                    status_to_str(TaskStatus::Running),
                ],
            )
            .map_err(|e| DomainError::Protocol(format!("mark_cancelled failed: {e}")))?;
            Ok(())
        })
        .await
    }

    async fn append_log(
        &self,
        task_id: i64,
        level: LogLevel,
        message: &str,
    ) -> Result<(), DomainError> {
        let msg_owned = message.to_string();
        self.run_blocking(move |conn| {
            let now = Utc::now().timestamp();
            conn.execute(
                "INSERT INTO task_logs (task_id, ts, level, message) VALUES (?1, ?2, ?3, ?4)",
                params![task_id, now, log_level_to_str(level), msg_owned],
            )
            .map_err(|e| DomainError::Protocol(format!("append_log failed: {e}")))?;
            Ok(())
        })
        .await
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used)]
mod tests {
    use super::*;
    use velox_domain::model::offer::{BookingCriteria, RailCriteria};
    use velox_domain::model::passenger::ContactInfo;
    use velox_domain::model::task::{PaymentPolicy, TriggerMode};
    use velox_domain::model::ticket::{BankKind, HoldSummary};
    use velox_domain::model::transport::{Locale, LocationId, TransportMode};

    fn sample_cfg(mode: TransportMode) -> SniperTaskConfig {
        SniperTaskConfig {
            mode,
            origin: LocationId::new("1"),
            destination: LocationId::new("2"),
            travel_dates: vec!["2026-12-10".into()],
            return_date: None,
            passengers: vec![],
            contact: ContactInfo {
                phone_digits: "63123456".into(),
                email: "a@b.tm".into(),
            },
            criteria: BookingCriteria::Rail(RailCriteria::default()),
            departure_time_min: None,
            departure_time_max: None,
            max_total_dirham: None,
            trigger: TriggerMode::Immediate {
                poll_interval_sec: 10,
            },
            payment_policy: PaymentPolicy::ReserveOnly {
                bank: BankKind::AltynAsyr,
            },
            locale: Locale::Tk,
            dry_run: false,
        }
    }

    #[tokio::test]
    async fn atomic_task_lifecycle_and_kv_work() {
        let repo = SqliteTaskRepository::open_in_memory().unwrap();
        assert_eq!(repo.schema_version().unwrap(), 1);

        let task = repo
            .create_task("Rail #606", &sample_cfg(TransportMode::Rail))
            .await
            .unwrap();
        // Only the first claim succeeds; concurrent second claim on Running must fail.
        assert!(repo.claim_for_execution(task.id).await.unwrap());
        assert!(!repo.claim_for_execution(task.id).await.unwrap());

        // Crash recovery resets Running without hold back to Pending.
        repo.recover_stale_tasks().unwrap();
        assert_eq!(
            repo.get_task(task.id).await.unwrap().unwrap().status,
            TaskStatus::Pending
        );
        assert!(repo.claim_for_execution(task.id).await.unwrap());

        let hold = BookingHold {
            hold_id: "h-1".into(),
            checkout_url: "https://railway.gov.tm/pay".into(),
            bank: BankKind::AltynAsyr,
            md_order: Some("md-1".into()),
            total_dirham: 4500,
            expires_at_unix: Some(1_900_000_000),
            summary: HoldSummary {
                mode: TransportMode::Rail,
                service_number: "606".into(),
                origin: "Aşgabat".into(),
                destination: "Türkmenbaşy".into(),
                departure_at: "2026-12-10 18:40".into(),
                arrival_at: "06:15".into(),
                unit_label: "Wagon 4".into(),
                total_dirham: 4500,
                pnr_or_booking_code: None,
            },
        };
        repo.mark_booking_locked(task.id, &hold).await.unwrap();
        assert!(!repo.claim_for_execution(task.id).await.unwrap());
        assert!(repo.mark_paying(task.id).await.unwrap());
        repo.mark_completed(task.id).await.unwrap();
        assert_eq!(
            repo.get_task(task.id).await.unwrap().unwrap().status,
            TaskStatus::Completed
        );

        repo.set_kv("k1", "v1").unwrap();
        assert_eq!(repo.get_kv("k1").unwrap().as_deref(), Some("v1"));
        repo.delete_kv("k1").unwrap();
        assert_eq!(repo.get_kv("k1").unwrap(), None);
    }
}
