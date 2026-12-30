use chrono::{DateTime, Utc};
use rusqlite::Connection;

use rusqlite::params;
use serde::{Deserialize, Serialize};
use std::path::Path;
use thiserror::Error;
use tracing::info;

#[derive(Debug, Error)]
pub enum CamoError {
    #[error("sqlite database error: {0}")]
    Db(#[from] rusqlite::Error),
    #[error("component not found: {0}")]
    NotFound(String),
    #[error("invalid telemetry increment")]
    InvalidIncrement,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "SCREAMING_SNAKE_CASE")]
pub enum AlertSeverity {
    Nominal,
    Advisory,
    Critical,
    Grounded,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ComponentRecord {
    pub component_id: String,
    pub aircraft_reg: String,
    pub part_name: String,
    pub ata_chapter: String,
    pub hours_accumulated: f64,
    pub tbo_hours_limit: f64,
    pub cycles_accumulated: u32,
    pub tbo_cycles_limit: u32,
    pub vibration_rms: f64,
    pub egt_margin_c: f64,
    pub updated_at: DateTime<Utc>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FailurePrediction {
    pub component_id: String,
    pub aircraft_reg: String,
    pub part_name: String,
    pub severity: AlertSeverity,
    pub remaining_useful_hours: f64,
    pub remaining_useful_cycles: u32,
    pub failure_prob_50h: f64,
    pub recommended_action: String,
}

pub struct CamoStore {
    conn: Connection,
}

impl CamoStore {
    pub fn open(path: impl AsRef<Path>) -> Result<Self, CamoError> {
        let conn = Connection::open(path)?;
        Self::init(conn)
    }

    pub fn in_memory() -> Result<Self, CamoError> {
        let conn = Connection::open_in_memory()?;
        Self::init(conn)
    }

    fn init(conn: Connection) -> Result<Self, CamoError> {
        let _: String = conn
            .query_row("PRAGMA journal_mode = WAL;", [], |row| row.get(0))
            .unwrap_or_else(|_| "memory".to_string());
        conn.execute_batch(
            "
            PRAGMA synchronous = NORMAL;
            CREATE TABLE IF NOT EXISTS camo_components (
                component_id TEXT PRIMARY KEY,
                aircraft_reg TEXT NOT NULL,
                part_name TEXT NOT NULL,
                ata_chapter TEXT NOT NULL,
                hours_accumulated REAL NOT NULL,
                tbo_hours_limit REAL NOT NULL,
                cycles_accumulated INTEGER NOT NULL,
                tbo_cycles_limit INTEGER NOT NULL,
                vibration_rms REAL NOT NULL,
                egt_margin_c REAL NOT NULL,
                updated_at TEXT NOT NULL
            );
            CREATE TABLE IF NOT EXISTS camo_flight_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                component_id TEXT NOT NULL,
                delta_hours REAL NOT NULL,
                delta_cycles INTEGER NOT NULL,
                vibration_rms REAL NOT NULL,
                egt_margin_c REAL NOT NULL,
                logged_at TEXT NOT NULL
            );
            ",
        )?;
        Ok(Self { conn })
    }

    pub fn upsert_component(&self, record: &ComponentRecord) -> Result<(), CamoError> {
        self.conn.execute(
            "
            INSERT INTO camo_components (
                component_id, aircraft_reg, part_name, ata_chapter,
                hours_accumulated, tbo_hours_limit, cycles_accumulated, tbo_cycles_limit,
                vibration_rms, egt_margin_c, updated_at
            ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11)
            ON CONFLICT(component_id) DO UPDATE SET
                aircraft_reg = excluded.aircraft_reg,
                part_name = excluded.part_name,
                ata_chapter = excluded.ata_chapter,
                hours_accumulated = excluded.hours_accumulated,
                tbo_hours_limit = excluded.tbo_hours_limit,
                cycles_accumulated = excluded.cycles_accumulated,
                tbo_cycles_limit = excluded.tbo_cycles_limit,
                vibration_rms = excluded.vibration_rms,
                egt_margin_c = excluded.egt_margin_c,
                updated_at = excluded.updated_at
            ",
            params![
                record.component_id,
                record.aircraft_reg,
                record.part_name,
                record.ata_chapter,
                record.hours_accumulated,
                record.tbo_hours_limit,
                record.cycles_accumulated,
                record.tbo_cycles_limit,
                record.vibration_rms,
                record.egt_margin_c,
                record.updated_at.to_rfc3339(),
            ],
        )?;
        Ok(())
    }

    pub fn log_flight_usage(
        &self,
        component_id: &str,
        delta_hours: f64,
        delta_cycles: u32,
        vibration_rms: f64,
        egt_margin_c: f64,
    ) -> Result<ComponentRecord, CamoError> {
        if delta_hours < 0.0 || vibration_rms < 0.0 {
            return Err(CamoError::InvalidIncrement);
        }
        let now = Utc::now().to_rfc3339();
        let affected = self.conn.execute(
            "
            UPDATE camo_components
            SET hours_accumulated = hours_accumulated + ?1,
                cycles_accumulated = cycles_accumulated + ?2,
                vibration_rms = ?3,
                egt_margin_c = ?4,
                updated_at = ?5
            WHERE component_id = ?6
            ",
            params![
                delta_hours,
                delta_cycles,
                vibration_rms,
                egt_margin_c,
                now,
                component_id
            ],
        )?;
        if affected == 0 {
            return Err(CamoError::NotFound(component_id.to_string()));
        }
        self.conn.execute(
            "
            INSERT INTO camo_flight_logs (
                component_id, delta_hours, delta_cycles, vibration_rms, egt_margin_c, logged_at
            ) VALUES (?1, ?2, ?3, ?4, ?5, ?6)
            ",
            params![
                component_id,
                delta_hours,
                delta_cycles,
                vibration_rms,
                egt_margin_c,
                now
            ],
        )?;
        info!(component_id, "Logged CAMO flight usage");
        self.get_component(component_id)
    }

    pub fn get_component(&self, component_id: &str) -> Result<ComponentRecord, CamoError> {
        self.conn
            .query_row(
                "
                SELECT component_id, aircraft_reg, part_name, ata_chapter,
                       hours_accumulated, tbo_hours_limit, cycles_accumulated, tbo_cycles_limit,
                       vibration_rms, egt_margin_c, updated_at
                FROM camo_components
                WHERE component_id = ?1
                ",
                params![component_id],
                Self::row_to_record,
            )
            .map_err(|_| CamoError::NotFound(component_id.to_string()))
    }

    pub fn list_components(&self) -> Result<Vec<ComponentRecord>, CamoError> {
        let mut stmt = self.conn.prepare(
            "
            SELECT component_id, aircraft_reg, part_name, ata_chapter,
                   hours_accumulated, tbo_hours_limit, cycles_accumulated, tbo_cycles_limit,
                   vibration_rms, egt_margin_c, updated_at
            FROM camo_components
            ORDER BY aircraft_reg ASC, component_id ASC
            ",
        )?;
        let rows = stmt.query_map([], Self::row_to_record)?;
        let mut out = Vec::new();
        for row in rows {
            out.push(row?);
        }
        Ok(out)
    }

    pub fn evaluate_all(&self) -> Result<Vec<FailurePrediction>, CamoError> {
        let items = self.list_components()?;
        Ok(items.iter().map(predict_failure).collect())
    }

    fn row_to_record(row: &rusqlite::Row<'_>) -> rusqlite::Result<ComponentRecord> {
        let updated_raw: String = row.get(10)?;
        let updated_at = DateTime::parse_from_rfc3339(&updated_raw)
            .map(|dt| dt.with_timezone(&Utc))
            .unwrap_or_else(|_| Utc::now());
        Ok(ComponentRecord {
            component_id: row.get(0)?,
            aircraft_reg: row.get(1)?,
            part_name: row.get(2)?,
            ata_chapter: row.get(3)?,
            hours_accumulated: row.get(4)?,
            tbo_hours_limit: row.get(5)?,
            cycles_accumulated: row.get(6)?,
            tbo_cycles_limit: row.get(7)?,
            vibration_rms: row.get(8)?,
            egt_margin_c: row.get(9)?,
            updated_at,
        })
    }
}

pub fn predict_failure(record: &ComponentRecord) -> FailurePrediction {
    let raw_rem_hours = (record.tbo_hours_limit - record.hours_accumulated).max(0.0);
    let rem_cycles = record.tbo_cycles_limit.saturating_sub(record.cycles_accumulated);

    let hour_ratio = if record.tbo_hours_limit > 0.0 {
        record.hours_accumulated / record.tbo_hours_limit
    } else {
        1.0
    };
    let cycle_ratio = if record.tbo_cycles_limit > 0 {
        f64::from(record.cycles_accumulated) / f64::from(record.tbo_cycles_limit)
    } else {
        1.0
    };
    let wear_ratio = hour_ratio.max(cycle_ratio);

    // Sensor penalty from vibration RMS (ips) and EGT margin degradation.
    let vib_penalty = (record.vibration_rms / 0.85).clamp(0.0, 1.5);
    let egt_penalty = if record.egt_margin_c < 15.0 {
        ((15.0 - record.egt_margin_c) / 15.0).clamp(0.0, 1.0)
    } else {
        0.0
    };

    // Weibull-inspired hazard score over next 50 flight hours.
    let beta = 2.6_f64;
    let raw_hazard = wear_ratio.powf(beta) * 0.65 + vib_penalty * 0.25 + egt_penalty * 0.20;
    let hazard = raw_hazard.clamp(0.0, 1.0);
    let adjusted_rem_hours = (raw_rem_hours * (1.0 - vib_penalty * 0.18)).max(0.0);

    let is_grounded = raw_rem_hours <= 0.0 || rem_cycles == 0 || hazard >= 0.88;
    let (severity, recommended_action) = if is_grounded {
        (
            AlertSeverity::Grounded,
            format!(
                "AOG inmediato ({}): límite TBO/sensor excedido. Ejecutar Overhaul / boroscopía RAV 145.",
                record.ata_chapter
            ),
        )
    } else if hazard >= 0.68 || adjusted_rem_hours < 40.0 || rem_cycles < 25 {
        (
            AlertSeverity::Critical,
            format!(
                "Programar inspección NDT en <15h ({}h restantes). Revisar vibración ({:.2} ips).",
                adjusted_rem_hours.round(),
                record.vibration_rms
            ),
        )
    } else if hazard >= 0.45 || wear_ratio >= 0.78 {
        (
            AlertSeverity::Advisory,
            format!(
                "Planificar orden de trabajo CAMO en próximo check A ({}h / {} ciclos restantes).",
                adjusted_rem_hours.round(),
                rem_cycles
            ),
        )
    } else {
        (
            AlertSeverity::Nominal,
            "Parámetros dentro de envolvente nominal RAV 43.".to_string(),
        )
    };

    FailurePrediction {
        component_id: record.component_id.clone(),
        aircraft_reg: record.aircraft_reg.clone(),
        part_name: record.part_name.clone(),
        severity,
        remaining_useful_hours: (adjusted_rem_hours * 10.0).round() / 10.0,
        remaining_useful_cycles: rem_cycles,
        failure_prob_50h: (hazard * 1000.0).round() / 1000.0,
        recommended_action,
    }
}

pub fn seed_venezuelan_fleet(store: &CamoStore) -> Result<(), CamoError> {
    let now = Utc::now();
    let samples = [
        ComponentRecord {
            component_id: "YV3041-PT6A-HOT".to_string(),
            aircraft_reg: "YV-3041".to_string(),
            part_name: "Sección Caliente PT6A-67D".to_string(),
            ata_chapter: "ATA-72".to_string(),
            hours_accumulated: 3420.0,
            tbo_hours_limit: 3600.0,
            cycles_accumulated: 2890,
            tbo_cycles_limit: 3000,
            vibration_rms: 0.42,
            egt_margin_c: 11.0,
            updated_at: now,
        },
        ComponentRecord {
            component_id: "YV2890-MLG-ACT".to_string(),
            aircraft_reg: "YV-2890".to_string(),
            part_name: "Actuador Tren Principal LH".to_string(),
            ata_chapter: "ATA-32".to_string(),
            hours_accumulated: 1850.0,
            tbo_hours_limit: 4000.0,
            cycles_accumulated: 1410,
            tbo_cycles_limit: 3500,
            vibration_rms: 0.14,
            egt_margin_c: 35.0,
            updated_at: now,
        },
        ComponentRecord {
            component_id: "UAS-M300-ROTOR".to_string(),
            aircraft_reg: "UAS-INSP-01".to_string(),
            part_name: "Conjunto Propulsión Brushless".to_string(),
            ata_chapter: "UAS-PROP".to_string(),
            hours_accumulated: 465.0,
            tbo_hours_limit: 500.0,
            cycles_accumulated: 920,
            tbo_cycles_limit: 1000,
            vibration_rms: 0.64,
            egt_margin_c: 22.0,
            updated_at: now,
        },
    ];
    for item in &samples {
        store.upsert_component(item)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn camo_sqlite_logs_and_predicts_degradation() {
        let store = CamoStore::in_memory().expect("open memory sqlite");
        seed_venezuelan_fleet(&store).expect("seed fleet");
        let updated = store
            .log_flight_usage("YV3041-PT6A-HOT", 185.0, 115, 0.72, 8.0)
            .expect("log usage");
        assert!(updated.hours_accumulated >= 3600.0);
        let pred = predict_failure(&updated);
        assert_eq!(pred.severity, AlertSeverity::Grounded);
        assert_eq!(pred.remaining_useful_cycles, 0);
    }
}
