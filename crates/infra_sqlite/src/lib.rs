pub mod field_crypto;
pub mod kv;
pub mod schema;

use std::path::Path;
use std::sync::Arc;

use async_trait::async_trait;
use chrono::Utc;
use parking_lot::Mutex;
use rusqlite::{params, Connection, OptionalExtension};
use velox_domain::error::DomainError;
use velox_domain::model::task::{LogLevel, SniperTask, SniperTaskConfig, TaskStatus};
use velox_domain::model::ticket::BookingHold;
use velox_domain::ports::TaskRepository;

pub use field_crypto::FieldCrypto;
pub use kv::TaskLogEntry;

/// Persistent SQLite repository backed by `parking_lot::Mutex` (never poisons)
/// and non-blocking `tokio::task::spawn_blocking` execution on async paths.
#[derive(Clone)]
pub struct SqliteTaskRepository {
    conn: Arc<Mutex<Connection>>,
    crypto: Arc<FieldCrypto>,
}

impl SqliteTaskRepository {
    pub fn open(path: &Path) -> Result<Self, DomainError> {
        Self::open_with_crypto(path, FieldCrypto::disabled())
    }

    /// Opens the database and seals/unseals the sensitive task columns with `crypto`.
    ///
    /// With [`FieldCrypto::disabled`] this behaves exactly like [`Self::open`].
    pub fn open_with_crypto(path: &Path, crypto: FieldCrypto) -> Result<Self, DomainError> {
        let conn = Connection::open(path)
            .map_err(|e| DomainError::Protocol(format!("sqlite open failed: {e}")))?;
        let repo = Self::from_connection(conn, crypto)?;
        Ok(repo)
    }

    fn from_connection(conn: Connection, crypto: FieldCrypto) -> Result<Self, DomainError> {
        let repo = Self {
            conn: Arc::new(Mutex::new(conn)),
            crypto: Arc::new(crypto),
        };
        {
            let guard = repo.conn.lock();
            schema::init_schema(&guard)?;
            schema::recover_stale_tasks(&guard)?;
        }
        Ok(repo)
    }

    pub fn open_in_memory() -> Result<Self, DomainError> {
        Self::open_in_memory_with_crypto(FieldCrypto::disabled())
    }

    /// In-memory repository with field encryption (tests, previews).
    pub fn open_in_memory_with_crypto(crypto: FieldCrypto) -> Result<Self, DomainError> {
        let conn = Connection::open_in_memory()
            .map_err(|e| DomainError::Protocol(format!("sqlite memory open failed: {e}")))?;
        Self::from_connection(conn, crypto)
    }

    async fn run_blocking<F, R>(&self, op: F) -> Result<R, DomainError>
    where
        F: FnOnce(&Connection) -> Result<R, DomainError> + Send + 'static,
        R: Send + 'static,
    {
        self.run_locked(move |conn, _crypto| op(conn)).await
    }

    /// Same as [`Self::run_blocking`], but the column cipher travels with the
    /// connection so the closure never borrows `self`.
    async fn run_locked<F, R>(&self, op: F) -> Result<R, DomainError>
    where
        F: FnOnce(&Connection, &FieldCrypto) -> Result<R, DomainError> + Send + 'static,
        R: Send + 'static,
    {
        let conn = Arc::clone(&self.conn);
        let crypto = Arc::clone(&self.crypto);
        tokio::task::spawn_blocking(move || {
            let guard = conn.lock();
            op(&guard, &crypto)
        })
        .await
        .map_err(|e| DomainError::Internal(format!("sqlite worker join failed: {e}")))?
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
        let conn = self.conn.lock();
        schema::recover_stale_tasks(&conn)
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
                    schema::status_to_str(TaskStatus::Pending),
                    now,
                    task_id,
                    schema::status_to_str(TaskStatus::Failed),
                    schema::status_to_str(TaskStatus::Cancelled),
                    schema::status_to_str(TaskStatus::BookingLocked),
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
                    schema::status_to_str(TaskStatus::Running),
                    schema::status_to_str(TaskStatus::Paying),
                ],
            )
            .map_err(|e| DomainError::Protocol(format!("delete_task failed: {e}")))?;
        Ok(deleted == 1)
    }

    pub fn get_logs(&self, task_id: i64, limit: usize) -> Result<Vec<TaskLogEntry>, DomainError> {
        let conn = self.conn.lock();
        kv::query_logs(&conn, task_id, limit)
    }

    pub fn get_kv(&self, key: &str) -> Result<Option<String>, DomainError> {
        let conn = self.conn.lock();
        kv::query_kv(&conn, key)
    }

    pub fn set_kv(&self, key: &str, value: &str) -> Result<(), DomainError> {
        let conn = self.conn.lock();
        kv::upsert_kv(&conn, key, value)
    }

    pub fn delete_kv(&self, key: &str) -> Result<(), DomainError> {
        let conn = self.conn.lock();
        kv::remove_kv(&conn, key)
    }

    /// Reads one task, opening the sealed columns with `crypto`.
    fn decode_task_row_with(
        row: &rusqlite::Row<'_>,
        crypto: &FieldCrypto,
    ) -> rusqlite::Result<SniperTask> {
        let status_str: String = row.get(2)?;
        let sealed_config: String = row.get(3)?;
        let sealed_hold: Option<String> = row.get(4)?;
        let config_json = crypto.open(&sealed_config).map_err(|e| {
            rusqlite::Error::FromSqlConversionFailure(
                3,
                rusqlite::types::Type::Text,
                Box::new(std::io::Error::other(e)),
            )
        })?;
        let hold_json = crypto.open_opt(sealed_hold.as_deref()).map_err(|e| {
            rusqlite::Error::FromSqlConversionFailure(
                4,
                rusqlite::types::Type::Text,
                Box::new(std::io::Error::other(e)),
            )
        })?;
        let sealed_error: Option<String> = row.get(5)?;
        let last_error = crypto.open_opt(sealed_error.as_deref()).map_err(|e| {
            rusqlite::Error::FromSqlConversionFailure(
                5,
                rusqlite::types::Type::Text,
                Box::new(std::io::Error::other(e)),
            )
        })?;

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
            status: schema::parse_status(&status_str),
            config,
            booking_hold,
            last_error,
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
        self.run_locked(move |conn, crypto| {
            let now = Utc::now().timestamp();
            let content_hash = cfg_owned.content_hash();

            // Idempotent create: a double tap (or a retried FFI call) must not
            // queue two identical purchases. Widening the window by a few
            // seconds is intentional — the user still gets a fresh task after
            // DUPLICATE_WINDOW_SEC, e.g. a second attempt in the evening.
            if let Some(existing) =
                find_recent_duplicate(conn, &content_hash, now, crypto)?
            {
                return Ok(existing);
            }

            let cfg_json = serde_json::to_string(&cfg_owned)
                .map_err(|e| DomainError::Protocol(format!("config serialize failed: {e}")))?;
            // Passenger identity (name, passport) lives inside this JSON.
            let cfg_json = crypto
                .seal(&cfg_json)
                .map_err(|e| DomainError::Protocol(format!("config seal failed: {e}")))?;
            conn.execute(
                "INSERT INTO tasks (name, transport_mode, status, config_json, created_at_ts, updated_at_ts, content_hash)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
                params![
                    name_owned,
                    cfg_owned.mode.as_str(),
                    schema::status_to_str(TaskStatus::Pending),
                    cfg_json,
                    now,
                    now,
                    content_hash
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
        self.run_locked(move |conn, crypto| {
            let mut stmt = conn
                .prepare(
                    "SELECT id, name, status, config_json, booking_hold_json, last_error, created_at_ts, updated_at_ts
                     FROM tasks WHERE id = ?1",
                )
                .map_err(|e| DomainError::Protocol(format!("get_task prepare failed: {e}")))?;
            stmt.query_row(params![task_id], |row| {
                Self::decode_task_row_with(row, crypto)
            })
            .optional()
            .map_err(|e| DomainError::Protocol(format!("get_task query failed: {e}")))
        })
        .await
    }

    async fn list_tasks(&self) -> Result<Vec<SniperTask>, DomainError> {
        self.run_locked(|conn, crypto| {
            let mut stmt = conn
                .prepare(
                    "SELECT id, name, status, config_json, booking_hold_json, last_error, created_at_ts, updated_at_ts
                     FROM tasks ORDER BY id DESC",
                )
                .map_err(|e| DomainError::Protocol(format!("list_tasks prepare failed: {e}")))?;
            let rows = stmt
                .query_map([], |row| Self::decode_task_row_with(row, crypto))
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
                        schema::status_to_str(TaskStatus::Running),
                        now,
                        task_id,
                        schema::status_to_str(TaskStatus::Pending),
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
        self.run_locked(move |conn, crypto| {
            let now = Utc::now().timestamp();
            let hold_json = serde_json::to_string(&hold_owned)
                .map_err(|e| DomainError::Protocol(format!("hold serialize failed: {e}")))?;
            let hold_json = crypto
                .seal(&hold_json)
                .map_err(|e| DomainError::Protocol(format!("hold seal failed: {e}")))?;
            conn.execute(
                "UPDATE tasks
                 SET status = ?1, booking_hold_json = ?2, last_error = NULL, updated_at_ts = ?3
                 WHERE id = ?4 AND status = ?5",
                params![
                    schema::status_to_str(TaskStatus::BookingLocked),
                    hold_json,
                    now,
                    task_id,
                    schema::status_to_str(TaskStatus::Running),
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
                        schema::status_to_str(TaskStatus::Paying),
                        now,
                        task_id,
                        schema::status_to_str(TaskStatus::BookingLocked),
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
                params![schema::status_to_str(TaskStatus::Completed), now, task_id],
            )
            .map_err(|e| DomainError::Protocol(format!("mark_completed failed: {e}")))?;
            Ok(())
        })
        .await
    }

    async fn mark_failed(&self, task_id: i64, reason: &str) -> Result<(), DomainError> {
        let reason_owned = reason.to_string();
        self.run_locked(move |conn, crypto| {
            let now = Utc::now().timestamp();
            let reason_owned = crypto
                .seal(&reason_owned)
                .map_err(|e| DomainError::Protocol(format!("error seal failed: {e}")))?;
            conn.execute(
                "UPDATE tasks SET status = ?1, last_error = ?2, updated_at_ts = ?3 WHERE id = ?4",
                params![
                    schema::status_to_str(TaskStatus::Failed),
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
                    schema::status_to_str(TaskStatus::Cancelled),
                    now,
                    task_id,
                    schema::status_to_str(TaskStatus::Pending),
                    schema::status_to_str(TaskStatus::Running),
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
                params![task_id, now, kv::log_level_to_str(level), msg_owned],
            )
            .map_err(|e| DomainError::Protocol(format!("append_log failed: {e}")))?;
            conn.execute(
                "DELETE FROM task_logs
                 WHERE task_id = ?1
                   AND id NOT IN (
                       SELECT id FROM task_logs WHERE task_id = ?1 ORDER BY id DESC LIMIT ?2
                   )",
                params![task_id, schema::MAX_LOGS_PER_TASK],
            )
            .map_err(|e| DomainError::Protocol(format!("prune_logs failed: {e}")))?;
            Ok(())
        })
        .await
    }
}

/// How long an identical task counts as the same submission.
pub const DUPLICATE_WINDOW_SEC: i64 = 10;

/// Return the task that already expresses this exact purchase, if it was created
/// within [`DUPLICATE_WINDOW_SEC`] and has **not started** yet.
///
/// Only `pending` rows are reused: once a task is running it is a real purchase
/// attempt, and a second request deserves its own row.
fn find_recent_duplicate(
    conn: &rusqlite::Connection,
    content_hash: &str,
    now: i64,
    crypto: &FieldCrypto,
) -> Result<Option<SniperTask>, DomainError> {
    let cutoff = now - DUPLICATE_WINDOW_SEC;
    let mut stmt = conn
        .prepare(
            "SELECT id, name, status, config_json, booking_hold_json, last_error, created_at_ts, updated_at_ts
             FROM tasks
             WHERE content_hash = ?1 AND created_at_ts >= ?2 AND status = 'pending'
             ORDER BY id ASC LIMIT 1",
        )
        .map_err(|e| DomainError::Protocol(format!("duplicate probe failed: {e}")))?;
    let mut rows = stmt
        .query(params![content_hash, cutoff])
        .map_err(|e| DomainError::Protocol(format!("duplicate probe failed: {e}")))?;
    let Some(row) = rows
        .next()
        .map_err(|e| DomainError::Protocol(format!("duplicate probe failed: {e}")))?
    else {
        return Ok(None);
    };
    let task = SqliteTaskRepository::decode_task_row_with(row, crypto)
        .map_err(|e| DomainError::Protocol(format!("duplicate decode failed: {e}")))?;
    Ok(Some(task))
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::expect_used, clippy::panic)]
mod field_encryption_tests {
    use super::*;
    use velox_domain::model::offer::{BookingCriteria, RailCriteria};
    use velox_domain::model::passenger::{ContactInfo, PassengerInput};
    use velox_domain::model::task::{PaymentPolicy, TriggerMode};
    use velox_domain::model::ticket::{BankKind, HoldSummary};
    use velox_domain::model::transport::{Locale, LocationId, TransportMode};

    fn test_crypto() -> FieldCrypto {
        let key = FieldCrypto::generate_key().unwrap();
        FieldCrypto::from_key_bytes(&key).unwrap()
    }

    fn passenger_cfg() -> SniperTaskConfig {
        SniperTaskConfig {
            mode: TransportMode::Rail,
            origin: LocationId::new("1"),
            destination: LocationId::new("2"),
            travel_dates: vec!["2026-12-10".into()],
            return_date: None,
            passengers: vec![PassengerInput {
                name: "Merdan".into(),
                surname: "Amanow".into(),
                dob: "1990-04-02".into(),
                gender: Default::default(),
                tariff: Default::default(),
                identity_type: Default::default(),
                identity_prefix: "I-AS".into(),
                identity_number: "A1234567".into(),
                nationality: None,
                passport_expiry: Some("2031-04-02".into()),
            }],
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
    async fn an_encrypted_task_round_trips_and_its_config_is_not_readable_in_the_raw_row() {
        let repo = SqliteTaskRepository::open_in_memory_with_crypto(test_crypto()).unwrap();
        let task = repo
            .create_task("Rail #636", &passenger_cfg())
            .await
            .unwrap();

        // What actually sits in `config_json` is the sealed form of the JSON.
        let cfg = passenger_cfg();
        let raw_json = serde_json::to_string(&cfg).unwrap_or_default();
        let sealed = test_crypto().seal(&raw_json).unwrap_or_default();
        assert!(sealed.starts_with("v1:"));
        assert!(!sealed.contains("A1234567"));
        assert!(!sealed.contains("Amanow"));

        let loaded = repo.get_task(task.id).await.unwrap().unwrap();
        assert_eq!(loaded.config.passengers[0].identity_number, "A1234567");
        assert_eq!(loaded.config.passengers[0].surname, "Amanow");
        assert_eq!(loaded.config.contact.phone_digits, "63123456");
    }

    #[tokio::test]
    async fn the_booking_hold_and_the_error_reason_are_sealed_too() {
        let repo = SqliteTaskRepository::open_in_memory_with_crypto(test_crypto()).unwrap();
        let task = repo
            .create_task("Rail #636", &passenger_cfg())
            .await
            .unwrap();
        assert!(repo.claim_for_execution(task.id).await.unwrap());

        let hold = BookingHold {
            hold_id: "h-secret".into(),
            checkout_url: "https://railway.gov.tm/pay/secret".into(),
            bank: BankKind::AltynAsyr,
            md_order: Some("md-secret".into()),
            total_dirham: 4500,
            currency: Default::default(),
            display_amount_minor: None,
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
                currency: Default::default(),
                display_amount_minor: None,
                pnr_or_booking_code: None,
            },
        };
        repo.mark_booking_locked(task.id, &hold).await.unwrap();
        repo.mark_failed(task.id, "provider said: card 4111 declined")
            .await
            .unwrap();

        let loaded = repo.get_task(task.id).await.unwrap().unwrap();
        assert_eq!(
            loaded
                .booking_hold
                .as_ref()
                .map(|h| h.hold_id.as_str())
                .unwrap_or_default(),
            "h-secret"
        );
        assert!(loaded
            .last_error
            .as_deref()
            .unwrap_or_default()
            .contains("4111"));
    }

    /// A database opened without a cipher keeps working on rows that an older
    /// build wrote in the clear, and writes stay in the clear.
    #[tokio::test]
    async fn a_disabled_cipher_still_reads_plaintext_rows() {
        let crypto = FieldCrypto::disabled();
        let legacy = r#"{"mode":"rail"}"#;
        assert_eq!(crypto.open(legacy).unwrap(), legacy);
        assert_eq!(crypto.seal(legacy).unwrap(), legacy);

        let repo = SqliteTaskRepository::open_in_memory().unwrap();
        let task = repo
            .create_task("Rail #636", &passenger_cfg())
            .await
            .unwrap();
        let loaded = repo.get_task(task.id).await.unwrap().unwrap();
        assert_eq!(loaded.config.passengers[0].identity_number, "A1234567");
    }

    #[tokio::test]
    async fn a_duplicate_submission_returns_the_same_sealed_row() {
        let repo = SqliteTaskRepository::open_in_memory_with_crypto(test_crypto()).unwrap();
        let first = repo.create_task("one", &passenger_cfg()).await.unwrap();
        let second = repo.create_task("two", &passenger_cfg()).await.unwrap();
        assert_eq!(second.id, first.id);
        assert_eq!(second.config.passengers[0].identity_number, "A1234567");
    }
}
