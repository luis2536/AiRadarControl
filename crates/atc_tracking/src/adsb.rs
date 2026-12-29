use adsb_deku::deku::DekuContainerRead;
use adsb_deku::Frame;
use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use thiserror::Error;
use tracing::info;

#[derive(Debug, Error)]
pub enum AdsbError {
    #[error("invalid JSON payload: {0}")]
    Json(#[from] serde_json::Error),
    #[error("invalid hex Mode-S frame: {0}")]
    Hex(#[from] hex::FromHexError),
    #[error("Mode-S frame decode error: {0}")]
    ModeSDecode(String),
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum AdsbSource {
    OpenSkyNetwork,
    AdsbxV2,
    ModeSDeku,
    OfflineReplay,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AdsbObservation {
    pub icao24: String,
    pub callsign: String,
    pub lat_deg: f64,
    pub lon_deg: f64,
    pub baro_alt_ft: f64,
    pub ground_speed_kt: f64,
    pub track_deg: f64,
    pub vertical_rate_fpm: f64,
    pub squawk: String,
    pub source: AdsbSource,
    pub observed_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModeSDecodeSummary {
    pub raw_hex: String,
    pub decoded_text: String,
    pub byte_len: usize,
}

pub fn decode_mode_s_hex(raw_hex: &str) -> Result<ModeSDecodeSummary, AdsbError> {
    let cleaned: String = raw_hex.chars().filter(|c| !c.is_whitespace()).collect();
    let bytes = hex::decode(&cleaned)?;
    let (_, frame) =
        <Frame as DekuContainerRead>::from_bytes((&bytes, 0)).map_err(|e| AdsbError::ModeSDecode(e.to_string()))?;
    let decoded_text = frame.to_string();
    info!(byte_len = bytes.len(), "Decoded Mode-S/ADS-B frame via adsb_deku");
    Ok(ModeSDecodeSummary {
        raw_hex: cleaned,
        decoded_text,
        byte_len: bytes.len(),
    })
}

pub fn parse_opensky_json(payload: &str) -> Result<Vec<AdsbObservation>, AdsbError> {
    let root: Value = serde_json::from_str(payload)?;
    let Some(states) = root.get("states").and_then(Value::as_array) else {
        return Ok(Vec::new());
    };
    let now = Utc::now();
    let mut out = Vec::new();
    for entry in states {
        let Some(arr) = entry.as_array() else {
            continue;
        };
        if arr.len() < 12 {
            continue;
        }
        let icao24 = arr[0].as_str().unwrap_or("000000").trim().to_uppercase();
        let callsign = arr[1]
            .as_str()
            .unwrap_or("N/A")
            .trim()
            .to_string();
        let (Some(lon_deg), Some(lat_deg)) = (arr[5].as_f64(), arr[6].as_f64()) else {
            continue;
        };
        let baro_alt_m = arr[7].as_f64().unwrap_or(0.0);
        let vel_mps = arr[9].as_f64().unwrap_or(0.0);
        let track_deg = arr[10].as_f64().unwrap_or(0.0);
        let vrate_mps = arr[11].as_f64().unwrap_or(0.0);
        out.push(AdsbObservation {
            icao24,
            callsign: if callsign.is_empty() {
                "UNKN".to_string()
            } else {
                callsign
            },
            lat_deg,
            lon_deg,
            baro_alt_ft: baro_alt_m * 3.28084,
            ground_speed_kt: vel_mps * 1.94384,
            track_deg,
            vertical_rate_fpm: vrate_mps * 196.85,
            squawk: "1200".to_string(),
            source: AdsbSource::OpenSkyNetwork,
            observed_at: now,
        });
    }
    Ok(out)
}

#[derive(Deserialize)]
struct AdsbxEnvelope {
    #[serde(default)]
    ac: Vec<AdsbxAircraft>,
}

#[derive(Deserialize)]
struct AdsbxAircraft {
    hex: Option<String>,
    flight: Option<String>,
    lat: Option<f64>,
    lon: Option<f64>,
    alt_baro: Option<Value>,
    gs: Option<f64>,
    track: Option<f64>,
    baro_rate: Option<f64>,
    squawk: Option<String>,
}

pub fn parse_adsbx_v2_json(payload: &str) -> Result<Vec<AdsbObservation>, AdsbError> {
    let env: AdsbxEnvelope = serde_json::from_str(payload)?;
    let now = Utc::now();
    let mut out = Vec::new();
    for ac in env.ac {
        let (Some(lat_deg), Some(lon_deg)) = (ac.lat, ac.lon) else {
            continue;
        };
        let alt_ft = match ac.alt_baro {
            Some(Value::Number(n)) => n.as_f64().unwrap_or(0.0),
            Some(Value::String(s)) if s.eq_ignore_ascii_case("ground") => 0.0,
            _ => 0.0,
        };
        out.push(AdsbObservation {
            icao24: ac.hex.unwrap_or_else(|| "000000".to_string()).to_uppercase(),
            callsign: ac
                .flight
                .unwrap_or_else(|| "N/A".to_string())
                .trim()
                .to_string(),
            lat_deg,
            lon_deg,
            baro_alt_ft: alt_ft,
            ground_speed_kt: ac.gs.unwrap_or(0.0),
            track_deg: ac.track.unwrap_or(0.0),
            vertical_rate_fpm: ac.baro_rate.unwrap_or(0.0),
            squawk: ac.squawk.unwrap_or_else(|| "2000".to_string()),
            source: AdsbSource::AdsbxV2,
            observed_at: now,
        });
    }
    Ok(out)
}

pub fn replay_maiquetia_tracks() -> Vec<AdsbObservation> {
    let now = Utc::now();
    vec![
        AdsbObservation {
            icao24: "0D811A".to_string(),
            callsign: "LRC402".to_string(),
            lat_deg: 10.642,
            lon_deg: -67.080,
            baro_alt_ft: 8500.0,
            ground_speed_kt: 260.0,
            track_deg: 105.0,
            vertical_rate_fpm: -150.0,
            squawk: "4211".to_string(),
            source: AdsbSource::OfflineReplay,
            observed_at: now,
        },
        AdsbObservation {
            icao24: "0D824F".to_string(),
            callsign: "VVC118".to_string(),
            lat_deg: 10.618,
            lon_deg: -66.890,
            baro_alt_ft: 8200.0,
            ground_speed_kt: 245.0,
            track_deg: 278.0,
            vertical_rate_fpm: 150.0,
            squawk: "4235".to_string(),
            source: AdsbSource::OfflineReplay,
            observed_at: now,
        },
        AdsbObservation {
            icao24: "0D8401".to_string(),
            callsign: "EST884".to_string(),
            lat_deg: 10.745,
            lon_deg: -66.960,
            baro_alt_ft: 14500.0,
            ground_speed_kt: 340.0,
            track_deg: 170.0,
            vertical_rate_fpm: -1500.0,
            squawk: "5102".to_string(),
            source: AdsbSource::OfflineReplay,
            observed_at: now,
        },
        AdsbObservation {
            icao24: "0D89B2".to_string(),
            callsign: "AMW205".to_string(),
            lat_deg: 10.480,
            lon_deg: -67.210,
            baro_alt_ft: 19000.0,
            ground_speed_kt: 390.0,
            track_deg: 72.0,
            vertical_rate_fpm: 0.0,
            squawk: "5120".to_string(),
            source: AdsbSource::OfflineReplay,
            observed_at: now,
        },
    ]
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn opensky_and_adsbx_and_mode_s_parse_cleanly() {
        let opensky = r#"{
            "time": 1700000000,
            "states": [["0d811a", "LRC402  ", "Venezuela", 1700000000, 1700000000, -67.08, 10.64, 2590.8, false, 133.7, 105.0, -6.1]]
        }"#;
        let obs = parse_opensky_json(opensky).expect("opensky parses");
        assert_eq!(obs.len(), 1);
        assert_eq!(obs[0].callsign, "LRC402");

        let adsbx = r#"{"ac":[{"hex":"0d824f","flight":"VVC118 ","lat":10.618,"lon":-66.89,"alt_baro":8200,"gs":245.0,"track":278.0}]}"#;
        let obs2 = parse_adsbx_v2_json(adsbx).expect("adsbx parses");
        assert_eq!(obs2.len(), 1);
        assert_eq!(obs2[0].icao24, "0D824F");

        let decoded = decode_mode_s_hex("8da2c1bd587ba2adb31799cb802b").expect("mode-s decodes");
        assert_eq!(decoded.byte_len, 14);
        assert!(!decoded.decoded_text.is_empty());
    }
}
