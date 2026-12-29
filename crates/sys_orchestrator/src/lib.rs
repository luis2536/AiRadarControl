use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use std::collections::HashSet;
use std::time::Duration;
use thiserror::Error;
use tokio::process::Command;
use tokio::time::timeout;
use tracing::{info, warn};

#[derive(Debug, Error)]
pub enum OrchestratorError {
    #[error("task not in allowlist: {0}")]
    NotAllowlisted(String),
    #[error("execution timed out after {0} ms")]
    Timeout(u64),
    #[error("process error: {0}")]
    Process(String),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum SystemTask {
    CheckLocalServices,
    ReindexRavCorpus,
    ExportTelemetryBundle,
    ProbeOverlayNetwork,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TaskExecutionResult {
    pub task: SystemTask,
    pub dry_run: bool,
    pub success: bool,
    pub command_preview: String,
    pub stdout: String,
    pub stderr: String,
    pub executed_at: DateTime<Utc>,
}

pub struct SysOrchestrator {
    allowlist: HashSet<SystemTask>,
    dry_run_default: bool,
    timeout_ms: u64,
}

impl Default for SysOrchestrator {
    fn default() -> Self {
        let mut allowlist = HashSet::new();
        allowlist.insert(SystemTask::CheckLocalServices);
        allowlist.insert(SystemTask::ReindexRavCorpus);
        allowlist.insert(SystemTask::ExportTelemetryBundle);
        allowlist.insert(SystemTask::ProbeOverlayNetwork);
        Self {
            allowlist,
            dry_run_default: true,
            timeout_ms: 5000,
        }
    }
}

impl SysOrchestrator {
    pub fn with_timeout(mut self, timeout_ms: u64) -> Self {
        self.timeout_ms = timeout_ms.max(250);
        self
    }

    pub fn is_dry_run_default(&self) -> bool {
        self.dry_run_default
    }

    pub async fn run_task(
        &self,
        task: SystemTask,
        dry_run_override: Option<bool>,
    ) -> Result<TaskExecutionResult, OrchestratorError> {
        if !self.allowlist.contains(&task) {
            return Err(OrchestratorError::NotAllowlisted(format!("{task:?}")));
        }
        let dry_run = dry_run_override.unwrap_or(self.dry_run_default);
        let (program, args) = Self::resolve_allowlisted_command(task);
        let preview = format!("{program} {}", args.join(" "));

        if dry_run {
            info!(task = ?task, preview = %preview, "Dry-run orchestrator task validated");
            return Ok(TaskExecutionResult {
                task,
                dry_run: true,
                success: true,
                command_preview: preview.clone(),
                stdout: format!("[DRY-RUN] Validado comando permitido: {preview}"),
                stderr: String::new(),
                executed_at: Utc::now(),
            });
        }

        let mut cmd = Command::new(program);
        cmd.args(&args);
        let fut = cmd.output();
        match timeout(Duration::from_millis(self.timeout_ms), fut).await {
            Ok(Ok(output)) => {
                let success = output.status.success();
                Ok(TaskExecutionResult {
                    task,
                    dry_run: false,
                    success,
                    command_preview: preview,
                    stdout: String::from_utf8_lossy(&output.stdout).to_string(),
                    stderr: String::from_utf8_lossy(&output.stderr).to_string(),
                    executed_at: Utc::now(),
                })
            }
            Ok(Err(err)) => {
                warn!(task = ?task, error = %err, "Allowlisted binary unavailable in lab environment");
                Err(OrchestratorError::Process(err.to_string()))
            }
            Err(_) => Err(OrchestratorError::Timeout(self.timeout_ms)),
        }
    }

    fn resolve_allowlisted_command(task: SystemTask) -> (&'static str, Vec<&'static str>) {
        match task {
            SystemTask::CheckLocalServices => (
                "python3",
                vec!["-c", "import sys; print('AegisATC-PyRuntime OK', sys.version.split()[0])"],
            ),
            SystemTask::ReindexRavCorpus => (
                "python3",
                vec!["-m", "rag_engine.indexer", "--check"],
            ),
            SystemTask::ExportTelemetryBundle => (
                "python3",
                vec!["-c", "print('telemetry_bundle_ready=true')"],
            ),
            SystemTask::ProbeOverlayNetwork => ("tailscale", vec!["status", "--json"]),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[tokio::test]
    async fn dry_run_is_enabled_by_default_and_succeeds() {
        let orch = SysOrchestrator::default();
        assert!(orch.is_dry_run_default());
        let res = orch
            .run_task(SystemTask::ProbeOverlayNetwork, None)
            .await
            .expect("dry run passes");
        assert!(res.dry_run);
        assert!(res.success);
        assert!(res.command_preview.contains("tailscale"));
    }
}
