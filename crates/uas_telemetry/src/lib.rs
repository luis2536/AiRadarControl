use chrono::{DateTime, Utc};
use mavlink::dialects::ardupilotmega;
use serde::{Deserialize, Serialize};
use thiserror::Error;
use tracing::{info, warn};

#[derive(Debug, Error)]
pub enum UasError {
    #[error("mavlink connection error: {0}")]
    Mavlink(String),
    #[error("geofence violation: {0}")]
    GeofenceViolation(String),
    #[error("mission safety check failed: {0}")]
    UnsafeMission(String),
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct UasTelemetryFrame {
    pub uas_id: String,
    pub system_id: u8,
    pub lat_deg: f64,
    pub lon_deg: f64,
    pub alt_agl_m: f32,
    pub ground_speed_mps: f32,
    pub heading_deg: f32,
    pub battery_pct: u8,
    pub armed: bool,
    pub timestamp: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Waypoint {
    pub seq: u16,
    pub lat_deg: f64,
    pub lon_deg: f64,
    pub alt_agl_m: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct GeofenceCylinder {
    pub name: String,
    pub center_lat: f64,
    pub center_lon: f64,
    pub radius_nm: f64,
    pub max_agl_m: f32,
    pub prohibited: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MissionValidationReport {
    pub approved: bool,
    pub violations: Vec<String>,
    pub rth_altitude_m: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CrackDetectionBox {
    pub label: String,
    pub confidence: f32,
    pub x_norm: f32,
    pub y_norm: f32,
    pub w_norm: f32,
    pub h_norm: f32,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VisionPipelinePacket {
    pub uas_id: String,
    pub rtsp_source: String,
    pub component: String,
    pub detections: Vec<CrackDetectionBox>,
    pub captured_at: DateTime<Utc>,
}

pub fn build_ardupilot_heartbeat(armed: bool) -> ardupilotmega::MavMessage {
    let base_mode = if armed {
        ardupilotmega::MavModeFlag::MAV_MODE_FLAG_SAFETY_ARMED
    } else {
        ardupilotmega::MavModeFlag::empty()
    };
    ardupilotmega::MavMessage::HEARTBEAT(ardupilotmega::HEARTBEAT_DATA {
        custom_mode: 0,
        mavtype: ardupilotmega::MavType::MAV_TYPE_QUADROTOR,
        autopilot: ardupilotmega::MavAutopilot::MAV_AUTOPILOT_ARDUPILOTMEGA,
        base_mode,
        system_status: ardupilotmega::MavState::MAV_STATE_ACTIVE,
        mavlink_version: 3,
    })
}

pub fn decode_mav_message(
    uas_id: &str,
    system_id: u8,
    msg: &ardupilotmega::MavMessage,
) -> Option<UasTelemetryFrame> {
    match msg {
        ardupilotmega::MavMessage::GLOBAL_POSITION_INT(pos) => {
            let speed = (((pos.vx as f32).powi(2) + (pos.vy as f32).powi(2)).sqrt()) / 100.0;
            Some(UasTelemetryFrame {
                uas_id: uas_id.to_string(),
                system_id,
                lat_deg: f64::from(pos.lat) / 1e7,
                lon_deg: f64::from(pos.lon) / 1e7,
                alt_agl_m: pos.relative_alt as f32 / 1000.0,
                ground_speed_mps: speed,
                heading_deg: pos.hdg as f32 / 100.0,
                battery_pct: 85,
                armed: true,
                timestamp: Utc::now(),
            })
        }
        _ => None,
    }
}

pub fn connect_mavlink_endpoint(
    addr: &str,
) -> Result<Box<dyn mavlink::MavConnection<ardupilotmega::MavMessage> + Send + Sync>, UasError> {
    mavlink::connect::<ardupilotmega::MavMessage>(addr).map_err(|e| UasError::Mavlink(e.to_string()))
}

pub fn default_venezuela_geofences() -> Vec<GeofenceCylinder> {
    vec![
        GeofenceCylinder {
            name: "CTR SVMI Maiquetía (5 NM NFZ)".to_string(),
            center_lat: 10.6012,
            center_lon: -66.9912,
            radius_nm: 5.0,
            max_agl_m: 0.0,
            prohibited: true,
        },
        GeofenceCylinder {
            name: "CTR SVMC La Chinita (5 NM NFZ)".to_string(),
            center_lat: 10.5582,
            center_lon: -71.7279,
            radius_nm: 5.0,
            max_agl_m: 0.0,
            prohibited: true,
        },
        GeofenceCylinder {
            name: "Techo Nacional RAV-107 (400 ft / 120 m)".to_string(),
            center_lat: 10.5000,
            center_lon: -66.9000,
            radius_nm: 250.0,
            max_agl_m: 120.0,
            prohibited: false,
        },
    ]
}

pub fn validate_mission(
    waypoints: &[Waypoint],
    battery_pct: u8,
    fences: &[GeofenceCylinder],
) -> MissionValidationReport {
    let mut violations = Vec::new();
    if waypoints.is_empty() {
        violations.push("La misión no contiene waypoints.".to_string());
    }
    if battery_pct < 25 {
        violations.push(format!(
            "Batería insuficiente ({battery_pct}% < 25% mínimo de fail-safe RTH)."
        ));
    }

    for wp in waypoints {
        for fence in fences {
            let dist_nm = haversine_nm(wp.lat_deg, wp.lon_deg, fence.center_lat, fence.center_lon);
            if fence.prohibited && dist_nm <= fence.radius_nm {
                violations.push(format!(
                    "WP#{} invade zona prohibida '{}' (dist={:.2} NM <= {:.1} NM).",
                    wp.seq, fence.name, dist_nm, fence.radius_nm
                ));
            } else if !fence.prohibited && dist_nm <= fence.radius_nm && wp.alt_agl_m > fence.max_agl_m
            {
                violations.push(format!(
                    "WP#{} excede techo '{}' ({:.1}m > {:.1}m).",
                    wp.seq, fence.name, wp.alt_agl_m, fence.max_agl_m
                ));
            }
        }
    }

    let approved = violations.is_empty();
    if approved {
        info!(count = waypoints.len(), "UAS mission passed RAV-107 geofence validation");
    } else {
        warn!(count = violations.len(), "UAS mission rejected by geofence validator");
    }

    MissionValidationReport {
        approved,
        violations,
        rth_altitude_m: 60.0,
    }
}

pub fn haversine_nm(lat1: f64, lon1: f64, lat2: f64, lon2: f64) -> f64 {
    let r_nm = 3440.065_f64;
    let dlat = (lat2 - lat1).to_radians();
    let dlon = (lon2 - lon1).to_radians();
    let a = (dlat / 2.0).sin().powi(2)
        + lat1.to_radians().cos() * lat2.to_radians().cos() * (dlon / 2.0).sin().powi(2);
    2.0 * r_nm * a.sqrt().atan2((1.0 - a).sqrt())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn mission_inside_svmi_ctr_is_rejected() {
        let fences = default_venezuela_geofences();
        let wps = vec![Waypoint {
            seq: 1,
            lat_deg: 10.602,
            lon_deg: -66.985,
            alt_agl_m: 45.0,
        }];
        let report = validate_mission(&wps, 85, &fences);
        assert!(!report.approved);
        assert!(report.violations.iter().any(|v| v.contains("SVMI")));
    }

    #[test]
    fn mavlink_global_pos_decodes_cleanly() {
        let msg = ardupilotmega::MavMessage::GLOBAL_POSITION_INT(
            ardupilotmega::GLOBAL_POSITION_INT_DATA {
                time_boot_ms: 1000,
                lat: 105_000_000,
                lon: -669_000_000,
                alt: 950_000,
                relative_alt: 45_000,
                vx: 500,
                vy: 0,
                vz: 0,
                hdg: 9000,
            },
        );
        let frame = decode_mav_message("UAS-DELT-01", 1, &msg).expect("decoded");
        assert!((frame.alt_agl_m - 45.0).abs() < 0.01);
        assert!((frame.heading_deg - 90.0).abs() < 0.1);
    }
}
