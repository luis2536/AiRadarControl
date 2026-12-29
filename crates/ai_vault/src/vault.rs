use aes_gcm::aead::{Aead, KeyInit};
use aes_gcm::{Aes256Gcm, Nonce};
use chrono::{DateTime, Utc};
use rand::RngCore;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::fmt;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::RwLock;
use thiserror::Error;
use tracing::{info, warn};
use zeroize::{Zeroize, ZeroizeOnDrop};

#[derive(Debug, Error)]
pub enum VaultError {
    #[error("invalid API key format")]
    InvalidKey,
    #[error("vault I/O failure: {0}")]
    Io(#[from] std::io::Error),
    #[error("serialization failure: {0}")]
    Serde(#[from] serde_json::Error),
    #[error("encryption failure")]
    Crypto,
    #[error("provider request failed: {0}")]
    Provider(String),
}

#[derive(Clone, Zeroize, ZeroizeOnDrop)]
pub struct SecretKey {
    inner: String,
}

impl SecretKey {
    pub fn new(raw: impl Into<String>) -> Result<Self, VaultError> {
        let trimmed = raw.into().trim().to_string();
        if trimmed.len() < 8 {
            return Err(VaultError::InvalidKey);
        }
        Ok(Self { inner: trimmed })
    }

    pub fn expose(&self) -> &str {
        &self.inner
    }

    pub fn masked_prefix(&self) -> String {
        let chars: Vec<char> = self.inner.chars().collect();
        if chars.len() <= 6 {
            return "***".to_string();
        }
        let head: String = chars.iter().take(4).collect();
        let tail: String = chars.iter().rev().take(2).collect::<Vec<_>>().into_iter().rev().collect();
        format!("{head}••••{tail}")
    }
}

impl fmt::Debug for SecretKey {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(f, "SecretKey([REDACTED])")
    }
}

#[derive(Clone, Serialize, Deserialize)]
pub struct VaultConfig {
    pub endpoint_url: String,
    pub model: String,
    pub embedding_model: String,
    pub allow_offline_fallback: bool,
}

impl Default for VaultConfig {
    fn default() -> Self {
        Self {
            endpoint_url: "https://api.openai.com/v1".to_string(),
            model: "gpt-4o-mini".to_string(),
            embedding_model: "text-embedding-3-small".to_string(),
            allow_offline_fallback: true,
        }
    }
}

impl fmt::Debug for VaultConfig {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("VaultConfig")
            .field("endpoint_url", &self.endpoint_url)
            .field("model", &self.model)
            .field("allow_offline_fallback", &self.allow_offline_fallback)
            .finish()
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VaultStatus {
    pub key_configured: bool,
    pub masked_key: Option<String>,
    pub endpoint_url: String,
    pub model: String,
    pub allow_offline_fallback: bool,
    pub updated_at: Option<DateTime<Utc>>,
}

#[derive(Serialize, Deserialize)]
struct EncryptedVaultDisk {
    nonce_hex: String,
    ciphertext_hex: String,
    config: VaultConfig,
    updated_at: DateTime<Utc>,
}

pub struct KeyVault {
    storage_path: Option<PathBuf>,
    master_salt: [u8; 32],
    state: RwLock<VaultState>,
}

struct VaultState {
    key: Option<SecretKey>,
    config: VaultConfig,
    updated_at: Option<DateTime<Utc>>,
}

impl KeyVault {
    pub fn in_memory(config: VaultConfig) -> Self {
        Self {
            storage_path: None,
            master_salt: derive_local_key("aegis-atc-local-first-salt"),
            state: RwLock::new(VaultState {
                key: None,
                config,
                updated_at: None,
            }),
        }
    }

    pub fn open(storage_path: impl AsRef<Path>, config: VaultConfig) -> Result<Self, VaultError> {
        let path = storage_path.as_ref().to_path_buf();
        let salt = derive_local_key(&path.to_string_lossy());
        let vault = Self {
            storage_path: Some(path.clone()),
            master_salt: salt,
            state: RwLock::new(VaultState {
                key: None,
                config,
                updated_at: None,
            }),
        };

        if path.exists() {
            vault.load_from_disk(&path)?;
        }
        Ok(vault)
    }

    pub fn register_key(
        &self,
        raw_key: impl Into<String>,
        endpoint_override: Option<String>,
        model_override: Option<String>,
    ) -> Result<VaultStatus, VaultError> {
        let secret = SecretKey::new(raw_key)?;
        let now = Utc::now();
        {
            let mut guard = self.state.write().map_err(|_| VaultError::Crypto)?;
            if let Some(ep) = endpoint_override.filter(|s| !s.trim().is_empty()) {
                guard.config.endpoint_url = ep.trim().to_string();
            }
            if let Some(m) = model_override.filter(|s| !s.trim().is_empty()) {
                guard.config.model = m.trim().to_string();
            }
            guard.key = Some(secret);
            guard.updated_at = Some(now);
            if let Some(ref path) = self.storage_path {
                self.persist_locked(path, &guard)?;
            }
        }
        info!("AI Vault API key registered/rotated (secret redacted)");
        Ok(self.status())
    }

    pub fn clear_key(&self) -> Result<VaultStatus, VaultError> {
        let mut guard = self.state.write().map_err(|_| VaultError::Crypto)?;
        guard.key = None;
        guard.updated_at = Some(Utc::now());
        if let Some(ref path) = self.storage_path {
            if path.exists() {
                if let Err(err) = fs::remove_file(path) {
                    warn!("Unable to remove vault file cleanly: {}", err);
                }
            }
        }
        Ok(self.status_from_guard(&guard))
    }

    pub fn status(&self) -> VaultStatus {
        match self.state.read() {
            Ok(guard) => self.status_from_guard(&guard),
            Err(_) => VaultStatus {
                key_configured: false,
                masked_key: None,
                endpoint_url: String::new(),
                model: String::new(),
                allow_offline_fallback: true,
                updated_at: None,
            },
        }
    }

    pub fn active_credentials(&self) -> Option<(SecretKey, VaultConfig)> {
        let guard = self.state.read().ok()?;
        let key = guard.key.clone()?;
        Some((key, guard.config.clone()))
    }

    pub fn config(&self) -> VaultConfig {
        self.state
            .read()
            .map(|g| g.config.clone())
            .unwrap_or_default()
    }

    fn status_from_guard(&self, guard: &VaultState) -> VaultStatus {
        VaultStatus {
            key_configured: guard.key.is_some(),
            masked_key: guard.key.as_ref().map(SecretKey::masked_prefix),
            endpoint_url: guard.config.endpoint_url.clone(),
            model: guard.config.model.clone(),
            allow_offline_fallback: guard.config.allow_offline_fallback,
            updated_at: guard.updated_at,
        }
    }

    fn persist_locked(&self, path: &Path, guard: &VaultState) -> Result<(), VaultError> {
        let Some(ref secret) = guard.key else {
            return Ok(());
        };
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent)?;
        }
        let cipher = Aes256Gcm::new_from_slice(&self.master_salt).map_err(|_| VaultError::Crypto)?;
        let mut nonce_bytes = [0u8; 12];
        rand::thread_rng().fill_bytes(&mut nonce_bytes);
        let nonce = Nonce::from_slice(&nonce_bytes);
        let ciphertext = cipher
            .encrypt(nonce, secret.expose().as_bytes())
            .map_err(|_| VaultError::Crypto)?;

        let envelope = EncryptedVaultDisk {
            nonce_hex: hex::encode(nonce_bytes),
            ciphertext_hex: hex::encode(ciphertext),
            config: guard.config.clone(),
            updated_at: guard.updated_at.unwrap_or_else(Utc::now),
        };
        let payload = serde_json::to_string_pretty(&envelope)?;
        fs::write(path, payload)?;
        Ok(())
    }

    fn load_from_disk(&self, path: &Path) -> Result<(), VaultError> {
        let raw = fs::read_to_string(path)?;
        let envelope: EncryptedVaultDisk = serde_json::from_str(&raw)?;
        let nonce_bytes = hex::decode(&envelope.nonce_hex).map_err(|_| VaultError::Crypto)?;
        let ciphertext = hex::decode(&envelope.ciphertext_hex).map_err(|_| VaultError::Crypto)?;
        if nonce_bytes.len() != 12 {
            return Err(VaultError::Crypto);
        }
        let cipher = Aes256Gcm::new_from_slice(&self.master_salt).map_err(|_| VaultError::Crypto)?;
        let nonce = Nonce::from_slice(&nonce_bytes);
        let mut plaintext = cipher
            .decrypt(nonce, ciphertext.as_slice())
            .map_err(|_| VaultError::Crypto)?;
        let key_str = String::from_utf8(plaintext.clone()).map_err(|_| VaultError::Crypto)?;
        plaintext.zeroize();

        let secret = SecretKey::new(key_str)?;
        let mut guard = self.state.write().map_err(|_| VaultError::Crypto)?;
        guard.key = Some(secret);
        guard.config = envelope.config;
        guard.updated_at = Some(envelope.updated_at);
        Ok(())
    }
}

fn derive_local_key(context: &str) -> [u8; 32] {
    let mut hasher = Sha256::new();
    hasher.update(b"AegisATC-Vault-v1:");
    hasher.update(context.as_bytes());
    let digest = hasher.finalize();
    let mut out = [0u8; 32];
    out.copy_from_slice(&digest);
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn secret_key_debug_never_leaks_raw_value() {
        let secret = SecretKey::new("sk-test-1234567890abcdef").expect("valid key");
        let debug_out = format!("{secret:?}");
        assert!(!debug_out.contains("1234567890"));
        assert!(debug_out.contains("REDACTED"));
    }

    #[test]
    fn encrypted_disk_roundtrip_works() {
        let tmp = std::env::temp_dir().join(format!("aegis_vault_test_{}.json", std::process::id()));
        let vault = KeyVault::open(&tmp, VaultConfig::default()).expect("open vault");
        let status = vault
            .register_key("sk-aegis-998877665544", None, None)
            .expect("register");
        assert!(status.key_configured);

        let reopened = KeyVault::open(&tmp, VaultConfig::default()).expect("reopen vault");
        let (key, _) = reopened.active_credentials().expect("credentials loaded");
        assert_eq!(key.expose(), "sk-aegis-998877665544");
        let _ = fs::remove_file(&tmp);
    }
}
