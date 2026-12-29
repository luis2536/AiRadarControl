use crate::vault::{KeyVault, VaultError};
use async_trait::async_trait;
use reqwest::Client;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::sync::Arc;
use std::time::Duration;
use tracing::{info, warn};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum ProviderMode {
    LiveEndpoint,
    OfflineHeuristic,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AiCompletionRequest {
    pub system_prompt: String,
    pub user_prompt: String,
    pub max_tokens: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AiCompletionResponse {
    pub text: String,
    pub mode: ProviderMode,
    pub model: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EmbeddingResponse {
    pub vector: Vec<f32>,
    pub mode: ProviderMode,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VisionInspectionRequest {
    pub frame_id: String,
    pub component: String,
    pub mean_luma: f32,
    pub edge_density: f32,
    pub contrast_score: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VisionInspectionResponse {
    pub frame_id: String,
    pub defect_detected: bool,
    pub severity: String,
    pub confidence: f32,
    pub summary: String,
    pub mode: ProviderMode,
}

#[async_trait]
pub trait IntelligenceProvider: Send + Sync {
    async fn complete(&self, req: AiCompletionRequest) -> Result<AiCompletionResponse, VaultError>;
    async fn embed(&self, text: &str) -> Result<EmbeddingResponse, VaultError>;
    async fn vision_inspect(
        &self,
        req: VisionInspectionRequest,
    ) -> Result<VisionInspectionResponse, VaultError>;
}

pub struct UnifiedAiRouter {
    vault: Arc<KeyVault>,
    client: Client,
}

impl UnifiedAiRouter {
    pub fn new(vault: Arc<KeyVault>) -> Self {
        let client = Client::builder()
            .timeout(Duration::from_secs(12))
            .build()
            .unwrap_or_else(|_| Client::new());
        Self { vault, client }
    }

    pub async fn test_connection(&self) -> (bool, ProviderMode, String) {
        let Some((key, config)) = self.vault.active_credentials() else {
            return (
                true,
                ProviderMode::OfflineHeuristic,
                "Sin API Key registrada: operando en modo Offline/Heurístico Local-First."
                    .to_string(),
            );
        };
        let url = format!("{}/models", config.endpoint_url.trim_end_matches('/'));
        match self.client.get(&url).bearer_auth(key.expose()).send().await {
            Ok(resp) if resp.status().is_success() => (
                true,
                ProviderMode::LiveEndpoint,
                format!("Conexión verificada con endpoint {}", config.endpoint_url),
            ),
            Ok(resp) => (
                false,
                ProviderMode::OfflineHeuristic,
                format!(
                    "Endpoint respondió HTTP {} — fallback offline activo",
                    resp.status().as_u16()
                ),
            ),
            Err(err) => (
                false,
                ProviderMode::OfflineHeuristic,
                format!("Sin red/timeout ({err}) — fallback offline activo"),
            ),
        }
    }

    fn heuristic_complete(&self, req: &AiCompletionRequest) -> AiCompletionResponse {
        let lower = req.user_prompt.to_lowercase();
        let text = if lower.contains("rav") || lower.contains("dron") || lower.contains("uas") {
            "Modo Offline RAV: Toda operación UAS sobre FIR Maiquetía requiere cumplimiento RAV 107 (techo 400 ft AGL fuera de CTR, autorización INAC en zonas controladas SVMI 5 NM y enlace C2/RTH verificado).".to_string()
        } else if lower.contains("stca") || lower.contains("conflicto") || lower.contains("svmi") {
            "Modo Offline ATC/STCA+: Verifique separación mínima radar (5 NM lateral / 1000 ft vertical) y MVA sobre Cordillera de la Costa (Ávila) antes de emitir vectorización de escape.".to_string()
        } else if lower.contains("camo") || lower.contains("mantenimiento") || lower.contains("ciclo")
        {
            "Modo Offline CAMO: Priorice inspección no destructiva (NDT) en componentes con RUL < 10% o > 85% de vida límite TBO conforme a RAV 43/145.".to_string()
        } else {
            format!(
                "Modo Offline Heurístico AegisATC: Consulta procesada localmente sobre '{}'.",
                req.user_prompt.chars().take(120).collect::<String>()
            )
        };
        AiCompletionResponse {
            text,
            mode: ProviderMode::OfflineHeuristic,
            model: "aegis-heuristic-local-v1".to_string(),
        }
    }

    fn deterministic_embedding(text: &str) -> Vec<f32> {
        let mut vec = vec![0.0_f32; 64];
        for token in text.to_lowercase().split_whitespace() {
            let mut hasher = Sha256::new();
            hasher.update(token.as_bytes());
            let digest = hasher.finalize();
            let idx = (digest[0] as usize) % vec.len();
            vec[idx] += 1.0;
        }
        let norm = vec.iter().map(|v| v * v).sum::<f32>().sqrt();
        if norm > 0.0 {
            for v in &mut vec {
                *v /= norm;
            }
        }
        vec
    }
}

#[derive(Serialize)]
struct OpenAiChatPayload<'a> {
    model: &'a str,
    max_tokens: u32,
    messages: Vec<OpenAiMessage<'a>>,
}

#[derive(Serialize)]
struct OpenAiMessage<'a> {
    role: &'a str,
    content: &'a str,
}

#[derive(Deserialize)]
struct OpenAiChatResponse {
    choices: Vec<OpenAiChoice>,
}

#[derive(Deserialize)]
struct OpenAiChoice {
    message: OpenAiChoiceMessage,
}

#[derive(Deserialize)]
struct OpenAiChoiceMessage {
    content: String,
}

#[derive(Serialize)]
struct OpenAiEmbedPayload<'a> {
    model: &'a str,
    input: &'a str,
}

#[derive(Deserialize)]
struct OpenAiEmbedResponse {
    data: Vec<OpenAiEmbedItem>,
}

#[derive(Deserialize)]
struct OpenAiEmbedItem {
    embedding: Vec<f32>,
}

#[async_trait]
impl IntelligenceProvider for UnifiedAiRouter {
    async fn complete(&self, req: AiCompletionRequest) -> Result<AiCompletionResponse, VaultError> {
        let config = self.vault.config();
        if let Some((key, active_cfg)) = self.vault.active_credentials() {
            let url = format!("{}/chat/completions", active_cfg.endpoint_url.trim_end_matches('/'));
            let payload = OpenAiChatPayload {
                model: &active_cfg.model,
                max_tokens: req.max_tokens.max(64),
                messages: vec![
                    OpenAiMessage {
                        role: "system",
                        content: &req.system_prompt,
                    },
                    OpenAiMessage {
                        role: "user",
                        content: &req.user_prompt,
                    },
                ],
            };
            match self
                .client
                .post(&url)
                .bearer_auth(key.expose())
                .json(&payload)
                .send()
                .await
            {
                Ok(resp) if resp.status().is_success() => {
                    if let Ok(parsed) = resp.json::<OpenAiChatResponse>().await {
                        if let Some(first) = parsed.choices.into_iter().next() {
                            info!("AI completion served via LiveEndpoint");
                            return Ok(AiCompletionResponse {
                                text: first.message.content,
                                mode: ProviderMode::LiveEndpoint,
                                model: active_cfg.model,
                            });
                        }
                    }
                }
                Ok(resp) => {
                    warn!("AI endpoint returned HTTP {}, engaging fallback", resp.status());
                }
                Err(err) => {
                    warn!("AI endpoint unreachable ({}), engaging fallback", err);
                }
            }
        }

        if config.allow_offline_fallback {
            Ok(self.heuristic_complete(&req))
        } else {
            Err(VaultError::Provider(
                "No active API key and offline fallback disabled".to_string(),
            ))
        }
    }

    async fn embed(&self, text: &str) -> Result<EmbeddingResponse, VaultError> {
        if let Some((key, active_cfg)) = self.vault.active_credentials() {
            let url = format!("{}/embeddings", active_cfg.endpoint_url.trim_end_matches('/'));
            let payload = OpenAiEmbedPayload {
                model: &active_cfg.embedding_model,
                input: text,
            };
            if let Ok(resp) = self
                .client
                .post(&url)
                .bearer_auth(key.expose())
                .json(&payload)
                .send()
                .await
            {
                if resp.status().is_success() {
                    if let Ok(parsed) = resp.json::<OpenAiEmbedResponse>().await {
                        if let Some(item) = parsed.data.into_iter().next() {
                            return Ok(EmbeddingResponse {
                                vector: item.embedding,
                                mode: ProviderMode::LiveEndpoint,
                            });
                        }
                    }
                }
            }
        }

        Ok(EmbeddingResponse {
            vector: Self::deterministic_embedding(text),
            mode: ProviderMode::OfflineHeuristic,
        })
    }

    async fn vision_inspect(
        &self,
        req: VisionInspectionRequest,
    ) -> Result<VisionInspectionResponse, VaultError> {
        let anomaly_score = (req.edge_density * 0.65 + req.contrast_score * 0.35).clamp(0.0, 1.0);
        let defect_detected = anomaly_score >= 0.58;
        let severity = if anomaly_score >= 0.80 {
            "CRITICAL"
        } else if defect_detected {
            "MODERATE"
        } else {
            "NOMINAL"
        };

        let prompt = format!(
            "Inspección estructural UAS en componente '{}': edge_density={:.2}, contrast={:.2}, luma={:.2}, severidad={}. Genera dictamen técnico breve.",
            req.component, req.edge_density, req.contrast_score, req.mean_luma, severity
        );
        let completion = self
            .complete(AiCompletionRequest {
                system_prompt: "Eres inspector aeronáutico NDT RAV 43/145.".to_string(),
                user_prompt: prompt,
                max_tokens: 160,
            })
            .await?;

        Ok(VisionInspectionResponse {
            frame_id: req.frame_id,
            defect_detected,
            severity: severity.to_string(),
            confidence: anomaly_score,
            summary: completion.text,
            mode: completion.mode,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn router_falls_back_to_offline_without_key() {
        let vault = Arc::new(KeyVault::in_memory(Default::default()));
        let router = UnifiedAiRouter::new(vault);
        let res = router
            .complete(AiCompletionRequest {
                system_prompt: "ATC".to_string(),
                user_prompt: "Analizar conflicto STCA en SVMI".to_string(),
                max_tokens: 128,
            })
            .await
            .expect("offline fallback succeeds");
        assert_eq!(res.mode, ProviderMode::OfflineHeuristic);
        assert!(res.text.contains("STCA+"));
    }
}
