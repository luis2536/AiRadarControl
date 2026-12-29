use crate::fusion::{FusedTrack, TrackClass};
use serde::{Deserialize, Serialize};
use uas_telemetry::haversine_nm;

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MetarReport {
    pub station: String,
    pub raw: String,
    pub wind_dir_deg: u16,
    pub wind_speed_kt: u16,
    pub visibility_m: u32,
    pub qnh_hpa: u16,
    pub temp_c: i16,
    pub dewpoint_c: i16,
    pub ifr_conditions: bool,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CdoProfilePoint {
    pub distance_to_touchdown_nm: f64,
    pub target_altitude_ft: f64,
    pub recommended_ias_kt: f64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SectorTfmAdvisory {
    pub sector_name: String,
    pub active_tracks: usize,
    pub saturation_pct: u8,
    pub ctot_slot_delay_min: u16,
    pub rerouting_recommended: bool,
    pub advisory_text: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum ConflictSeverity {
    Monitor,
    Caution,
    CriticalStca,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct EscapeManeuver {
    pub target_track_id: String,
    pub suggested_heading_deg: u16,
    pub suggested_altitude_ft: i32,
    pub mva_floor_ft: i32,
    pub rationale: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ConflictAlert {
    pub track_a: String,
    pub track_b: String,
    pub severity: ConflictSeverity,
    pub time_to_cpa_sec: f64,
    pub predicted_min_sep_nm: f64,
    pub vertical_sep_ft: f64,
    pub escape_maneuver: EscapeManeuver,
}

pub fn parse_metar(raw_metar: &str) -> MetarReport {
    let tokens: Vec<&str> = raw_metar.split_whitespace().collect();
    let station = tokens
        .iter()
        .find(|t| t.len() == 4 && t.chars().all(|c| c.is_ascii_uppercase()))
        .copied()
        .unwrap_or("SVMI")
        .to_string();

    let mut wind_dir_deg = 90_u16;
    let mut wind_speed_kt = 10_u16;
    let mut visibility_m = 9999_u32;
    let mut qnh_hpa = 1013_u16;
    let mut temp_c = 28_i16;
    let mut dewpoint_c = 22_i16;

    for tok in &tokens {
        if tok.ends_with("KT") && tok.len() >= 7 {
            if let Ok(dir) = tok[..3].parse::<u16>() {
                wind_dir_deg = dir;
            }
            if let Ok(spd) = tok[3..5].parse::<u16>() {
                wind_speed_kt = spd;
            }
        } else if tok.len() == 4 && tok.chars().all(|c| c.is_ascii_digit()) {
            if let Ok(vis) = tok.parse::<u32>() {
                visibility_m = vis;
            }
        } else if let Some(rest) = tok.strip_prefix('Q') {
            if rest.len() == 4 {
                if let Ok(q) = rest.parse::<u16>() {
                    qnh_hpa = q;
                }
            }
        } else if tok.contains('/') && tok.len() <= 7 {
            let parts: Vec<&str> = tok.split('/').collect();
            if parts.len() == 2 {
                if let (Ok(t), Ok(d)) = (
                    parts[0].replace('M', "-").parse::<i16>(),
                    parts[1].replace('M', "-").parse::<i16>(),
                ) {
                    temp_c = t;
                    dewpoint_c = d;
                }
            }
        }
    }

    let ifr_conditions = visibility_m < 5000 || raw_metar.contains("OVC00") || raw_metar.contains("TSRA");
    MetarReport {
        station,
        raw: raw_metar.trim().to_string(),
        wind_dir_deg,
        wind_speed_kt,
        visibility_m,
        qnh_hpa,
        temp_c,
        dewpoint_c,
        ifr_conditions,
    }
}

pub fn compute_cdo_profile(
    cruise_alt_ft: f64,
    field_elev_ft: f64,
    headwind_kt: f64,
) -> Vec<CdoProfilePoint> {
    let alt_to_lose = (cruise_alt_ft - field_elev_ft).max(1000.0);
    // 3-degree glide path adjusted slightly for headwind component.
    let tod_nm = (alt_to_lose / 318.0) * (1.0 - (headwind_kt / 400.0).clamp(-0.12, 0.12));
    let steps = 5;
    (0..=steps)
        .map(|i| {
            let frac = f64::from(i) / f64::from(steps);
            let dist = tod_nm * (1.0 - frac);
            let alt = field_elev_ft + alt_to_lose * (1.0 - frac);
            let ias = if alt > 10000.0 {
                280.0
            } else if dist > 12.0 {
                240.0
            } else {
                185.0
            };
            CdoProfilePoint {
                distance_to_touchdown_nm: (dist * 10.0).round() / 10.0,
                target_altitude_ft: alt.round(),
                recommended_ias_kt: ias,
            }
        })
        .collect()
}

pub fn evaluate_sector_tfm(
    sector_name: &str,
    tracks: &[FusedTrack],
    sector_capacity: usize,
    metar: &MetarReport,
) -> SectorTfmAdvisory {
    let cap = sector_capacity.max(1);
    let weather_factor = if metar.ifr_conditions { 1.25 } else { 1.0 };
    let sat = (((tracks.len() as f64 * weather_factor) / cap as f64) * 100.0).clamp(0.0, 100.0);
    let saturation_pct = sat.round() as u8;
    let rerouting_recommended = saturation_pct >= 80;
    let ctot_slot_delay_min = if saturation_pct >= 90 {
        15
    } else if rerouting_recommended {
        8
    } else {
        0
    };
    let advisory_text = if rerouting_recommended {
        format!(
            "Saturación {}% en {} (QNH {} hPa). Activar Rerouting TFM vía aerovía alterna UG431 y CTOT +{} min.",
            saturation_pct, sector_name, metar.qnh_hpa, ctot_slot_delay_min
        )
    } else {
        format!(
            "Flujo TFM nominal ({}% ocupación) en {}. CDO autorizado.",
            saturation_pct, sector_name
        )
    };

    SectorTfmAdvisory {
        sector_name: sector_name.to_string(),
        active_tracks: tracks.len(),
        saturation_pct,
        ctot_slot_delay_min,
        rerouting_recommended,
        advisory_text,
    }
}

/// Evaluates 3-minute (180s) predictive STCA+ conflicts with Ávila/Cordillera de la Costa MVA terrain clearance.
pub fn evaluate_stca_conflicts(tracks: &[FusedTrack], lookahead_sec: f64) -> Vec<ConflictAlert> {
    let horizon = lookahead_sec.clamp(30.0, 300.0);
    let mut alerts = Vec::new();

    for i in 0..tracks.len() {
        for j in (i + 1)..tracks.len() {
            let a = &tracks[i];
            let b = &tracks[j];
            if let Some(alert) = pair_conflict(a, b, horizon) {
                alerts.push(alert);
            }
        }
    }

    alerts.sort_by(|x, y| x.predicted_min_sep_nm.total_cmp(&y.predicted_min_sep_nm));
    alerts
}

fn pair_conflict(a: &FusedTrack, b: &FusedTrack, horizon_sec: f64) -> Option<ConflictAlert> {
    // Sample every 10 seconds up to horizon_sec to find CPA.
    let mut best_t = 0.0_f64;
    let mut min_nm = f64::MAX;
    let mut min_v_ft = f64::MAX;

    let steps = (horizon_sec / 10.0).ceil() as u32;
    for s in 0..=steps {
        let t = (f64::from(s) * 10.0).min(horizon_sec);
        let (lat_a, lon_a, alt_a) = project_track(a, t);
        let (lat_b, lon_b, alt_b) = project_track(b, t);
        let d_nm = haversine_nm(lat_a, lon_a, lat_b, lon_b);
        let v_ft = (alt_a - alt_b).abs();
        if d_nm < min_nm {
            min_nm = d_nm;
            min_v_ft = v_ft;
            best_t = t;
        }
    }

    let is_uas_pair = matches!(
        a.class,
        TrackClass::NonCooperativeUas | TrackClass::UnidentifiedTarget
    ) || matches!(
        b.class,
        TrackClass::NonCooperativeUas | TrackClass::UnidentifiedTarget
    );
    let lateral_threshold = if is_uas_pair { 2.5 } else { 5.0 };

    if min_nm > lateral_threshold || min_v_ft > 1000.0 {
        return None;
    }

    let severity = if min_nm <= 1.5 || (min_nm <= 3.0 && min_v_ft <= 500.0) {
        ConflictSeverity::CriticalStca
    } else if min_nm <= 3.5 {
        ConflictSeverity::Caution
    } else {
        ConflictSeverity::Monitor
    };

    // Determine terrain-aware escape maneuver around SVMI (South = Ávila MVA 10500 ft; North = Caribbean 2500 ft).
    let primary = if matches!(a.class, TrackClass::CooperativeAdsb | TrackClass::EmergencySquawk) {
        a
    } else {
        b
    };
    let south_of_svmi = primary.lat_deg < 10.60;
    let mva_floor_ft = if south_of_svmi { 10500 } else { 2500 };
    // Prefer vectoring North (360/020 deg) toward sea if near Cordillera de la Costa.
    let suggested_heading_deg = if south_of_svmi {
        20
    } else {
        ((primary.heading_deg + 35.0) % 360.0).round() as u16
    };
    let suggested_altitude_ft = ((primary.altitude_ft.round() as i32) + 1000).max(mva_floor_ft);

    Some(ConflictAlert {
        track_a: a.label.clone(),
        track_b: b.label.clone(),
        severity,
        time_to_cpa_sec: best_t,
        predicted_min_sep_nm: (min_nm * 100.0).round() / 100.0,
        vertical_sep_ft: min_v_ft.round(),
        escape_maneuver: EscapeManeuver {
            target_track_id: primary.label.clone(),
            suggested_heading_deg,
            suggested_altitude_ft,
            mva_floor_ft,
            rationale: format!(
                "Vectorizar {} rumbo {:03}° / {} ft (MVA sector: {} ft MSL).",
                primary.label, suggested_heading_deg, suggested_altitude_ft, mva_floor_ft
            ),
        },
    })
}

fn project_track(track: &FusedTrack, dt_sec: f64) -> (f64, f64, f64) {
    let dist_nm = track.ground_speed_kt * (dt_sec / 3600.0);
    let hdg_rad = track.heading_deg.to_radians();
    let dlat = (dist_nm * hdg_rad.cos()) / 60.0;
    let cos_lat = track.lat_deg.to_radians().cos().abs().max(0.2);
    let dlon = (dist_nm * hdg_rad.sin()) / (60.0 * cos_lat);
    let dalt = track.vertical_rate_fpm * (dt_sec / 60.0);
    (
        track.lat_deg + dlat,
        track.lon_deg + dlon,
        track.altitude_ft + dalt,
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::adsb::replay_maiquetia_tracks;
    use crate::fusion::TrackFusionEngine;

    #[test]
    fn stca_detects_converging_maiquetia_traffic_with_mva_escape() {
        let mut fusion = TrackFusionEngine::default();
        fusion.ingest_adsb(&replay_maiquetia_tracks());
        let alerts = evaluate_stca_conflicts(&fusion.snapshot(), 180.0);
        assert!(!alerts.is_empty());
        assert_eq!(alerts[0].severity, ConflictSeverity::CriticalStca);
    }

    #[test]
    fn metar_parser_extracts_svmi_fields() {
        let metar = parse_metar("METAR SVMI 291800Z 09014KT 4500 TSRA BKN015 Q1011 27/24");
        assert_eq!(metar.station, "SVMI");
        assert_eq!(metar.qnh_hpa, 1011);
        assert!(metar.ifr_conditions);
    }
}
