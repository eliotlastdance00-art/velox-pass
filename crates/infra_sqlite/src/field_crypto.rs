//! Field-level encryption for the sensitive columns of the local database.
//!
//! Passenger identity (name, passport) and the booking hold live in
//! `tasks.config_json` / `tasks.booking_hold_json` / `tasks.last_error`. A lost or
//! rooted phone must not reveal them, so those columns are sealed with an AEAD
//! cipher and a key that is supplied by the platform keystore.
//!
//! Design rules:
//! - the key never appears in a log or in an error message;
//! - a sealed value always carries the `v1:` marker, so plaintext written by an
//!   older build is still readable (and can be migrated);
//! - a value that claims to be sealed but does not open is an **error**, never a
//!   silent fallback to plaintext;
//! - no key configured ⇒ pass-through (an older build keeps working), flagged by
//!   [`FieldCrypto::is_enabled`].

use std::fmt;

use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_256_GCM, NONCE_LEN};
use ring::rand::{SecureRandom, SystemRandom};

/// Prefix of a sealed value. Chosen so it can never collide with JSON, which is
/// what these columns contain when encryption is off.
pub const SEALED_PREFIX: &str = "v1:";

/// 32 bytes of AES-256-GCM key material.
pub const KEY_LEN: usize = 32;

/// Marker used in place of a key when formatting/debugging.
const REDACTED: &str = "[key redacted]";

/// Column cipher for the local task table.
pub struct FieldCrypto {
    key: Option<LessSafeKey>,
}

impl fmt::Debug for FieldCrypto {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("FieldCrypto")
            .field("enabled", &self.is_enabled())
            .field("key", &REDACTED)
            .finish()
    }
}

impl FieldCrypto {
    /// Encryption disabled: values are stored as before.
    pub fn disabled() -> Self {
        Self { key: None }
    }

    /// Enables encryption with raw key bytes (from the Android keystore).
    ///
    /// Returns `None` when the bytes are not exactly [`KEY_LEN`], so a truncated
    /// or empty key can never silently degrade into "no encryption".
    pub fn from_key_bytes(bytes: &[u8]) -> Option<Self> {
        let key_bytes: [u8; KEY_LEN] = bytes.try_into().ok()?;
        let unbound = UnboundKey::new(&AES_256_GCM, &key_bytes).ok()?;
        Some(Self {
            key: Some(LessSafeKey::new(unbound)),
        })
    }

    /// Generates a fresh key. Used by the migration and by tests.
    pub fn generate_key() -> Option<[u8; KEY_LEN]> {
        let mut key = [0u8; KEY_LEN];
        SystemRandom::new().fill(&mut key).ok()?;
        Some(key)
    }

    pub fn is_enabled(&self) -> bool {
        self.key.is_some()
    }

    /// Seals `plaintext`, or returns it untouched when encryption is off.
    pub fn seal(&self, plaintext: &str) -> Result<String, String> {
        let Some(key) = self.key.as_ref() else {
            return Ok(plaintext.to_string());
        };
        if plaintext.starts_with(SEALED_PREFIX) {
            // Already sealed (idempotent update path).
            return Ok(plaintext.to_string());
        }
        let mut nonce_bytes = [0u8; NONCE_LEN];
        SystemRandom::new()
            .fill(&mut nonce_bytes)
            .map_err(|_| "field encryption: nonce generation failed".to_string())?;

        let mut in_out = plaintext.as_bytes().to_vec();
        key.seal_in_place_append_tag(
            Nonce::assume_unique_for_key(nonce_bytes),
            Aad::empty(),
            &mut in_out,
        )
        .map_err(|_| "field encryption: seal failed".to_string())?;

        Ok(format!(
            "{SEALED_PREFIX}{}:{}",
            hex::encode(nonce_bytes),
            hex::encode(in_out)
        ))
    }

    /// Opens a sealed value. Plaintext from an older build is returned as-is.
    ///
    /// A value that starts with [`SEALED_PREFIX`] but fails to open is an error:
    /// that means a wrong/lost key or a tampered row, which must not surface as
    /// readable garbage in the UI.
    pub fn open(&self, stored: &str) -> Result<String, String> {
        let Some(rest) = stored.strip_prefix(SEALED_PREFIX) else {
            return Ok(stored.to_string());
        };
        let Some(key) = self.key.as_ref() else {
            return Err("field decryption: sealed value but no key configured".to_string());
        };
        let (nonce_hex, cipher_hex) = rest
            .split_once(':')
            .ok_or_else(|| "field decryption: malformed sealed value".to_string())?;
        let nonce_vec =
            hex::decode(nonce_hex).map_err(|_| "field decryption: malformed nonce".to_string())?;
        let nonce_bytes: [u8; NONCE_LEN] = nonce_vec
            .try_into()
            .map_err(|_| "field decryption: wrong nonce length".to_string())?;
        let mut cipher = hex::decode(cipher_hex)
            .map_err(|_| "field decryption: malformed ciphertext".to_string())?;

        let opened = key.open_in_place(
            Nonce::assume_unique_for_key(nonce_bytes),
            Aad::empty(),
            cipher.as_mut_slice(),
        );
        match opened {
            Ok(plain) => String::from_utf8(plain.to_vec())
                .map_err(|_| "field decryption: payload is not UTF-8".to_string()),
            Err(_) => Err("field decryption: wrong key or tampered value".to_string()),
        }
    }

    /// Seals only when a value is present (nullable columns).
    pub fn seal_opt(&self, value: Option<&str>) -> Result<Option<String>, String> {
        value.map(|v| self.seal(v)).transpose()
    }

    /// Opens only when a value is present (nullable columns).
    pub fn open_opt(&self, value: Option<&str>) -> Result<Option<String>, String> {
        value.map(|v| self.open(v)).transpose()
    }
}

#[cfg(test)]
#[allow(clippy::unwrap_used, clippy::panic)]
mod tests {
    use super::*;

    fn crypto() -> FieldCrypto {
        let key = FieldCrypto::generate_key().unwrap();
        FieldCrypto::from_key_bytes(&key).unwrap()
    }

    #[test]
    fn round_trips_a_passport_payload() {
        let c = crypto();
        let plain = r#"{"passengers":[{"identity_number":"A1234567"}]}"#;
        let sealed = c.seal(plain).unwrap();
        assert!(sealed.starts_with(SEALED_PREFIX));
        assert!(!sealed.contains("A1234567"), "plaintext leaked: {sealed}");
        assert_eq!(c.open(&sealed).unwrap(), plain);
    }

    #[test]
    fn two_seals_of_the_same_value_differ() {
        let c = crypto();
        let a = c.seal("A1234567").unwrap();
        let b = c.seal("A1234567").unwrap();
        assert_ne!(a, b, "nonce must be fresh per value");
    }

    #[test]
    fn plaintext_written_by_an_older_build_still_opens() {
        let c = crypto();
        let legacy = r#"{"mode":"rail"}"#;
        assert_eq!(c.open(legacy).unwrap(), legacy);
    }

    #[test]
    fn a_sealed_value_without_a_key_is_an_error_not_garbage() {
        let sealed = crypto().seal("secret").unwrap();
        let err = FieldCrypto::disabled().open(&sealed).unwrap_err();
        assert!(err.contains("no key"));
    }

    #[test]
    fn a_wrong_key_fails_closed() {
        let sealed = crypto().seal("secret").unwrap();
        let other = crypto();
        assert!(other.open(&sealed).is_err());
    }

    #[test]
    fn a_tampered_value_fails_closed() {
        let c = crypto();
        let sealed = c.seal("secret").unwrap();
        let mut chars: Vec<char> = sealed.chars().collect();
        let last = chars.len() - 1;
        chars[last] = if chars[last] == 'a' { 'b' } else { 'a' };
        let tampered: String = chars.into_iter().collect();
        assert!(c.open(&tampered).is_err());
    }

    #[test]
    fn a_short_key_is_refused() {
        assert!(FieldCrypto::from_key_bytes(&[7u8; 16]).is_none());
        assert!(FieldCrypto::from_key_bytes(&[]).is_none());
    }

    #[test]
    fn sealing_is_idempotent() {
        let c = crypto();
        let once = c.seal("secret").unwrap();
        assert_eq!(c.seal(&once).unwrap(), once);
    }

    #[test]
    fn the_debug_output_never_reveals_the_key() {
        let rendered = format!("{:?}", crypto());
        assert!(rendered.contains(REDACTED));
        assert!(!rendered.contains("enabled: true, key: ["));
    }
}
