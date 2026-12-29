use ai_vault::{AiCompletionRequest, IntelligenceProvider, ProviderMode};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::sync::Arc;
use thiserror::Error;
use tracing::info;

#[derive(Debug, Error)]
pub enum RagError {
    #[error("query cannot be empty")]
    EmptyQuery,
    #[error("vault provider error: {0}")]
    Provider(#[from] ai_vault::VaultError),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RegulationChunk {
    pub doc_id: String,
    pub section: String,
    pub page: u32,
    pub title: String,
    pub content: String,
    pub keywords: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Citation {
    pub doc_id: String,
    pub section: String,
    pub page: u32,
    pub snippet: String,
    pub score: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RagAnswer {
    pub query: String,
    pub answer: String,
    pub citations: Vec<Citation>,
    pub provider_mode: ProviderMode,
}

pub struct RavKnowledgeBase {
    chunks: Vec<RegulationChunk>,
}

impl Default for RavKnowledgeBase {
    fn default() -> Self {
        Self::with_venezuelan_rav_corpus()
    }
}

impl RavKnowledgeBase {
    pub fn new(chunks: Vec<RegulationChunk>) -> Self {
        Self { chunks }
    }

    pub fn len(&self) -> usize {
        self.chunks.len()
    }

    pub fn is_empty(&self) -> bool {
        self.chunks.is_empty()
    }

    pub fn add_chunk(&mut self, chunk: RegulationChunk) {
        self.chunks.push(chunk);
    }

    pub fn with_venezuelan_rav_corpus() -> Self {
        let chunks = vec![
            RegulationChunk {
                doc_id: "RAV-107".to_string(),
                section: "RAV 107.15 / Operaciones UAS".to_string(),
                page: 14,
                title: "Límites de Altitud y Zonas Controladas (CTR) para RPA/UAS".to_string(),
                content: "Ninguna aeronave pilotada a distancia (RPA/UAS) podrá operar por encima de 400 pies AGL ni dentro de un radio de 5 millas náuticas de aeródromos controlados como Maiquetía (SVMI) o La Chinita (SVMC) sin autorización expresa de la Autoridad Aeronáutica (INAC) y coordinación ATC previa.".to_string(),
                keywords: vec!["uas", "dron", "rpa", "400", "agl", "ctr", "svmi", "inac", "geofencing", "107"].into_iter().map(String::from).collect(),
            },
            RegulationChunk {
                doc_id: "RAV-91".to_string(),
                section: "RAV 91.113 / Derecho de Paso y Separación".to_string(),
                page: 38,
                title: "Prevención de Colisiones y Mínimas de Separación".to_string(),
                content: "Toda aeronave no tripulada cederá el paso a aeronaves tripuladas. En espacio aéreo controlado del FIR Maiquetía, la separación radar estándar en ruta es de 5 NM horizontales o 1000 pies verticales (RVSM entre FL290 y FL410).".to_string(),
                keywords: vec!["separacion", "stca", "conflicto", "5nm", "1000ft", "rvsm", "maiquetia", "91"].into_iter().map(String::from).collect(),
            },
            RegulationChunk {
                doc_id: "RAV-43".to_string(),
                section: "RAV 43.09 / Mantenimiento y CAMO".to_string(),
                page: 21,
                title: "Control de Horas, Ciclos y Directivas de Aeronavegabilidad (AD)".to_string(),
                content: "El operador CAMO deberá mantener registro continuo e inalterable de horas de vuelo, ciclos de aterrizaje/presurización y cumplimiento de TBO/Directivas de Aeronavegabilidad antes de emitir el Certificado de Conformidad de Mantenimiento.".to_string(),
                keywords: vec!["camo", "mantenimiento", "tbo", "horas", "ciclos", "43", "ad", "aeronavegabilidad"].into_iter().map(String::from).collect(),
            },
            RegulationChunk {
                doc_id: "RAV-145".to_string(),
                section: "RAV 145.35 / Inspección NDT y Visión".to_string(),
                page: 47,
                title: "Inspecciones Estructurales y Ensayos No Destructivos (NDT)".to_string(),
                content: "Las inspecciones visuales asistidas por UAS de grietas en fuselaje, remaches y superficies de control deben documentar coordenadas de defecto, severidad y ser validadas por personal licenciado TMA/OMA RAV 145.".to_string(),
                keywords: vec!["ndt", "grieta", "fuselaje", "inspeccion", "vision", "yolo", "145", "oma"].into_iter().map(String::from).collect(),
            },
            RegulationChunk {
                doc_id: "OACI-ANEXO-11".to_string(),
                section: "Doc 4444 / 4D-TFM y CPDLC".to_string(),
                page: 112,
                title: "Gestión de Flujo, Descenso Continuo (CDO) y Enlace CPDLC".to_string(),
                content: "Los mensajes DCL/CPDLC (ACL, POS, route modification) reducen la saturación de frecuencia VHF. Las trayectorias 4D-TFM integran METAR/TAF para calcular CTOT y perfiles CDO libres de conflictos.".to_string(),
                keywords: vec!["cpdlc", "dcl", "tfm", "cdo", "ctot", "metar", "taf", "vhf", "atc"].into_iter().map(String::from).collect(),
            },
            RegulationChunk {
                doc_id: "AIP-VEN-SVMI".to_string(),
                section: "AIP Venezuela AD 2-SVMI / MVA".to_string(),
                page: 6,
                title: "Altitudes Mínimas de Vectorización (MVA) Cordillera de la Costa / El Ávila".to_string(),
                content: "Al sur de la pista 10/28 de SVMI se eleva el Macizo del Ávila (Pico Naiguatá 9072 ft MSL). Toda vectorización de escape STCA+ hacia el sector sur debe garantizar MVA mínima de 10500 ft MSL o desvío hacia el Mar Caribe (sector norte).".to_string(),
                keywords: vec!["svmi", "maiquetia", "mva", "avila", "terreno", "escape", "vector", "topografia"].into_iter().map(String::from).collect(),
            },
        ];
        Self { chunks }
    }

    pub fn retrieve(&self, query: &str, top_k: usize) -> Vec<Citation> {
        let query_tokens: HashSet<String> = tokenize(query);
        if query_tokens.is_empty() {
            return Vec::new();
        }
        let mut scored: Vec<Citation> = self
            .chunks
            .iter()
            .filter_map(|chunk| {
                let mut doc_tokens = tokenize(&chunk.content);
                doc_tokens.extend(tokenize(&chunk.title));
                doc_tokens.extend(chunk.keywords.iter().cloned());
                let overlap = query_tokens.intersection(&doc_tokens).count() as f32;
                if overlap == 0.0 {
                    return None;
                }
                let score = overlap / (query_tokens.len() as f32).sqrt();
                Some(Citation {
                    doc_id: chunk.doc_id.clone(),
                    section: chunk.section.clone(),
                    page: chunk.page,
                    snippet: chunk.content.clone(),
                    score: (score * 100.0).round() / 100.0,
                })
            })
            .collect();
        scored.sort_by(|a, b| b.score.total_cmp(&a.score));
        scored.truncate(top_k.max(1));
        scored
    }
}

pub struct RagCopilot {
    kb: RavKnowledgeBase,
    ai: Arc<dyn IntelligenceProvider>,
}

impl RagCopilot {
    pub fn new(kb: RavKnowledgeBase, ai: Arc<dyn IntelligenceProvider>) -> Self {
        Self { kb, ai }
    }

    pub async fn ask(&self, query: &str, top_k: usize) -> Result<RagAnswer, RagError> {
        if query.trim().is_empty() {
            return Err(RagError::EmptyQuery);
        }
        let citations = self.kb.retrieve(query, top_k);
        info!(query_len = query.len(), hits = citations.len(), "RAG RAV retrieval executed");

        let context_block = if citations.is_empty() {
            "Sin fragmentos RAV coincidentes; responder con precaución operacional.".to_string()
        } else {
            citations
                .iter()
                .map(|c| format!("[{} | {} | p.{}] {}", c.doc_id, c.section, c.page, c.snippet))
                .collect::<Vec<_>>()
                .join("\n")
        };

        let response = self
            .ai
            .complete(AiCompletionRequest {
                system_prompt: "Eres Copiloto Normativo RAV/OACI para aviación venezolana. Responde únicamente con base en las citas verificables proporcionadas.".to_string(),
                user_prompt: format!("Consulta: {query}\n\nFuentes:\n{context_block}"),
                max_tokens: 280,
            })
            .await?;

        let answer = if citations.is_empty() {
            response.text
        } else {
            let refs = citations
                .iter()
                .map(|c| format!("{} ({})", c.doc_id, c.section))
                .collect::<Vec<_>>()
                .join("; ");
            format!("{}\n\nCitas verificadas: {}", response.text, refs)
        };

        Ok(RagAnswer {
            query: query.to_string(),
            answer,
            citations,
            provider_mode: response.mode,
        })
    }
}

fn tokenize(input: &str) -> HashSet<String> {
    input
        .to_lowercase()
        .split(|c: char| !c.is_alphanumeric())
        .filter(|s| s.len() >= 2)
        .map(String::from)
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use ai_vault::{KeyVault, UnifiedAiRouter};

    #[tokio::test]
    async fn rag_returns_verifiable_rav_citations_offline() {
        let vault = Arc::new(KeyVault::in_memory(Default::default()));
        let ai: Arc<dyn IntelligenceProvider> = Arc::new(UnifiedAiRouter::new(vault));
        let copilot = RagCopilot::new(RavKnowledgeBase::default(), ai);

        let res = copilot
            .ask("Cuál es el límite de altitud para drones UAS cerca de SVMI?", 3)
            .await
            .expect("rag query succeeds");
        assert!(!res.citations.is_empty());
        assert_eq!(res.citations[0].doc_id, "RAV-107");
        assert!(res.answer.contains("RAV-107"));
    }
}
