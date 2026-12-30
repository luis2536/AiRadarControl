use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use tracing::info;
use uuid::Uuid;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum CpdlcDirection {
    Uplink,
    Downlink,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum CpdlcMessageType {
    AclClearance,
    PositionReport,
    LevelChange,
    RouteModification,
    WilcoAck,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CpdlcMessage {
    pub id: String,
    pub callsign: String,
    pub direction: CpdlcDirection,
    pub msg_type: CpdlcMessageType,
    pub text: String,
    pub acknowledged: bool,
    pub timestamp: DateTime<Utc>,
}

#[derive(Debug, Default)]
pub struct CpdlcLog {
    entries: Vec<CpdlcMessage>,
}

impl CpdlcLog {
    pub fn send_clearance(
        &mut self,
        callsign: &str,
        msg_type: CpdlcMessageType,
        text: &str,
    ) -> CpdlcMessage {
        let msg = CpdlcMessage {
            id: Uuid::new_v4().to_string(),
            callsign: callsign.to_string(),
            direction: CpdlcDirection::Uplink,
            msg_type,
            text: text.to_string(),
            acknowledged: false,
            timestamp: Utc::now(),
        };
        info!(callsign, "Logged CPDLC uplink");
        self.entries.push(msg.clone());
        msg
    }

    pub fn acknowledge(&mut self, msg_id: &str) -> bool {
        if let Some(entry) = self.entries.iter_mut().find(|m| m.id == msg_id) {
            entry.acknowledged = true;
            return true;
        }
        false
    }

    pub fn entries(&self) -> &[CpdlcMessage] {
        &self.entries
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum SectorId {
    SvmiApp,
    SvmiAccWest,
    SvmiAccEast,
    SvmcApp,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SectorHandoff {
    pub callsign: String,
    pub from_sector: SectorId,
    pub to_sector: SectorId,
    pub silent_accepted: bool,
    pub handoff_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CwpControllerState {
    pub cwp_id: String,
    pub active_sector: SectorId,
    pub active_tracks: usize,
    pub workload_index_pct: u8,
    pub assistant_macros_enabled: bool,
    pub contingency_role: String,
}

impl CwpControllerState {
    pub fn compute(
        cwp_id: &str,
        active_sector: SectorId,
        active_tracks: usize,
        assistant: bool,
    ) -> Self {
        let raw_wlc = active_tracks as f32 * if assistant { 5.5 } else { 8.0 };
        let workload_index_pct = raw_wlc.clamp(0.0, 100.0).round() as u8;
        let contingency_role = if workload_index_pct >= 85 {
            "SPLIT-SECTOR RECOMMENDED".to_string()
        } else {
            "PRIMARY".to_string()
        };
        Self {
            cwp_id: cwp_id.to_string(),
            active_sector,
            active_tracks,
            workload_index_pct,
            assistant_macros_enabled: assistant,
            contingency_role,
        }
    }

    pub fn silent_handoff(&self, callsign: &str, to_sector: SectorId) -> SectorHandoff {
        SectorHandoff {
            callsign: callsign.to_string(),
            from_sector: self.active_sector,
            to_sector,
            silent_accepted: true,
            handoff_at: Utc::now(),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn cpdlc_and_cwp_handoff_work() {
        let mut log = CpdlcLog::default();
        let msg = log.send_clearance("LRC402", CpdlcMessageType::LevelChange, "CLIMB TO FL120");
        assert!(log.acknowledge(&msg.id));
        assert!(log.entries()[0].acknowledged);

        let cwp = CwpControllerState::compute("CWP-01", SectorId::SvmiApp, 8, true);
        let handoff = cwp.silent_handoff("LRC402", SectorId::SvmiAccEast);
        assert!(handoff.silent_accepted);
    }
}
