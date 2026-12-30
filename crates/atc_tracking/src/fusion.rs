use crate::adsb::AdsbObservation;
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use uas_telemetry::UasTelemetryFrame;

use uas_telemetry::haversine_nm;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum TrackClass {
    CooperativeAdsb,
    NonCooperativeUas,
    UnidentifiedTarget,
    EmergencySquawk,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FusedTrack {
    pub track_id: String,
    pub label: String,
    pub class: TrackClass,
    pub lat_deg: f64,
    pub lon_deg: f64,
    pub altitude_ft: f64,
    pub ground_speed_kt: f64,
    pub heading_deg: f64,
    pub vertical_rate_fpm: f64,
    pub status_tag: String,
    pub nearest_manned_nm: Option<f64>,
    pub updated_at: DateTime<Utc>,
}

/// Alpha-Beta kinematic track fusion engine correlating cooperative ADS-B and non-cooperative/UAS tracks.
pub struct TrackFusionEngine {
    alpha: f64,
    tracks: HashMap<String, FusedTrack>,
}

impl Default for TrackFusionEngine {
    fn default() -> Self {
        Self::new(0.65)
    }
}

impl TrackFusionEngine {
    pub fn new(alpha: f64) -> Self {
        Self {
            alpha: alpha.clamp(0.1, 1.0),
            tracks: HashMap::new(),
        }
    }

    pub fn ingest_adsb(&mut self, observations: &[AdsbObservation]) {
        for obs in observations {
            let class = if matches!(obs.squawk.as_str(), "7500" | "7600" | "7700") {
                TrackClass::EmergencySquawk
            } else {
                TrackClass::CooperativeAdsb
            };
            let id = obs.icao24.clone();
            let blended = match self.tracks.get(&id) {
                Some(prev) => {
                    let d_alt = obs.baro_alt_ft - prev.altitude_ft;
                    let alt_ft = prev.altitude_ft + self.alpha * d_alt;
                    FusedTrack {
                        track_id: id.clone(),
                        label: obs.callsign.clone(),
                        class,
                        lat_deg: prev.lat_deg + self.alpha * (obs.lat_deg - prev.lat_deg),
                        lon_deg: prev.lon_deg + self.alpha * (obs.lon_deg - prev.lon_deg),
                        altitude_ft: alt_ft,
                        ground_speed_kt: obs.ground_speed_kt,
                        heading_deg: obs.track_deg,
                        vertical_rate_fpm: obs.vertical_rate_fpm,
                        status_tag: format!("ADS-B SQ:{}", obs.squawk),
                        nearest_manned_nm: None,
                        updated_at: obs.observed_at,
                    }
                }
                None => FusedTrack {
                    track_id: id.clone(),
                    label: obs.callsign.clone(),
                    class,
                    lat_deg: obs.lat_deg,
                    lon_deg: obs.lon_deg,
                    altitude_ft: obs.baro_alt_ft,
                    ground_speed_kt: obs.ground_speed_kt,
                    heading_deg: obs.track_deg,
                    vertical_rate_fpm: obs.vertical_rate_fpm,
                    status_tag: format!("ADS-B SQ:{}", obs.squawk),
                    nearest_manned_nm: None,
                    updated_at: obs.observed_at,
                },
            };
            self.tracks.insert(id, blended);
        }
        self.recompute_uas_separation();
    }

    pub fn ingest_uas(&mut self, frame: &UasTelemetryFrame) {
        let alt_ft = f64::from(frame.alt_agl_m) * 3.28084;
        let speed_kt = f64::from(frame.ground_speed_mps) * 1.94384;
        let id = frame.uas_id.clone();
        let track = FusedTrack {
            track_id: id.clone(),
            label: frame.uas_id.clone(),
            class: TrackClass::NonCooperativeUas,
            lat_deg: frame.lat_deg,
            lon_deg: frame.lon_deg,
            altitude_ft: alt_ft,
            ground_speed_kt: speed_kt,
            heading_deg: f64::from(frame.heading_deg),
            vertical_rate_fpm: 0.0,
            status_tag: format!("UAS BAT:{}%", frame.battery_pct),
            nearest_manned_nm: None,
            updated_at: frame.timestamp,
        };
        self.tracks.insert(id, track);
        self.recompute_uas_separation();
    }

    pub fn ingest_unidentified_radar_plot(
        &mut self,
        plot_id: &str,
        lat_deg: f64,
        lon_deg: f64,
        altitude_ft: f64,
        heading_deg: f64,
        speed_kt: f64,
    ) {
        let track = FusedTrack {
            track_id: plot_id.to_string(),
            label: format!("UNID-{plot_id}"),
            class: TrackClass::UnidentifiedTarget,
            lat_deg,
            lon_deg,
            altitude_ft,
            ground_speed_kt: speed_kt,
            heading_deg,
            vertical_rate_fpm: 0.0,
            status_tag: "PRIMARY-ONLY".to_string(),
            nearest_manned_nm: None,
            updated_at: Utc::now(),
        };
        self.tracks.insert(plot_id.to_string(), track);
        self.recompute_uas_separation();
    }

    pub fn snapshot(&self) -> Vec<FusedTrack> {
        let mut out: Vec<FusedTrack> = self.tracks.values().cloned().collect();
        out.sort_by(|a, b| a.track_id.cmp(&b.track_id));
        out
    }

    fn recompute_uas_separation(&mut self) {
        let manned: Vec<(f64, f64)> = self
            .tracks
            .values()
            .filter(|t| is_manned(t.class))
            .map(|t| (t.lat_deg, t.lon_deg))
            .collect();

        for track in self.tracks.values_mut() {
            if matches!(
                track.class,
                TrackClass::NonCooperativeUas | TrackClass::UnidentifiedTarget
            ) {
                let min_nm = manned
                    .iter()
                    .map(|(lat, lon)| haversine_nm(track.lat_deg, track.lon_deg, *lat, *lon))
                    .reduce(f64::min);
                track.nearest_manned_nm = min_nm.map(|d| (d * 100.0).round() / 100.0);
            }
        }
    }
}

fn is_manned(class: TrackClass) -> bool {
    match class {
        TrackClass::CooperativeAdsb | TrackClass::EmergencySquawk => true,
        TrackClass::NonCooperativeUas | TrackClass::UnidentifiedTarget => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::adsb::replay_maiquetia_tracks;

    #[test]
    fn fusion_correlates_manned_and_uas_separation() {
        let mut engine = TrackFusionEngine::default();
        engine.ingest_adsb(&replay_maiquetia_tracks());
        engine.ingest_uas(&UasTelemetryFrame {
            uas_id: "UAS-DELT-01".to_string(),
            system_id: 1,
            lat_deg: 10.630,
            lon_deg: -67.020,
            alt_agl_m: 90.0,
            ground_speed_mps: 12.0,
            heading_deg: 45.0,
            battery_pct: 80,
            armed: true,
            timestamp: Utc::now(),
        });
        let tracks = engine.snapshot();
        let uas = tracks
            .iter()
            .find(|t| t.track_id == "UAS-DELT-01")
            .expect("uas track present");
        assert!(uas.nearest_manned_nm.is_some());
    }
}
