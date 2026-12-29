//! Formato de backup do Alarme (arquivo de texto que o usuário salva fora do
//! celular). O núcleo Rust é dono do formato: exporta, valida e importa com
//! contagens conferidas — importação nunca substitui dados sem o usuário ver
//! quantos registros vêm no arquivo.

use crate::model::*;

pub const BACKUP_HEADER: &str = "ALARME-BACKUP v1";

#[derive(Debug, Clone, PartialEq)]
pub struct BackupData {
    pub exported_ms: i64,
    pub alarms: Vec<Alarm>,
    pub history: Vec<HistoryEvent>,
    /// Preferências como linhas "chave=valor" (valores percent-encoded).
    pub prefs: Vec<(String, String)>,
}

pub fn export_backup(
    alarms: &[Alarm],
    history: &[HistoryEvent],
    prefs: &[(String, String)],
    exported_ms: i64,
) -> String {
    let mut out = String::new();
    out.push_str(BACKUP_HEADER);
    out.push('\n');
    out.push_str(&format!("exported_ms={}\n", exported_ms));
    out.push_str(&format!("alarms={}\n", alarms.len()));
    for a in alarms {
        out.push_str(&a.to_line());
        out.push('\n');
    }
    out.push_str(&format!("history={}\n", history.len()));
    for e in history {
        out.push_str(&e.to_line());
        out.push('\n');
    }
    out.push_str(&format!("prefs={}\n", prefs.len()));
    for (k, v) in prefs {
        out.push_str(&format!("{}={}\n", k, encode(v)));
    }
    out.push_str("end\n");
    out
}

pub fn import_backup(content: &str) -> Result<BackupData, String> {
    let mut lines = content.lines();
    let header = lines.next().ok_or("arquivo vazio")?.trim();
    if header != BACKUP_HEADER {
        return Err("arquivo não é um backup do Alarme".into());
    }
    let mut exported_ms = 0i64;
    let mut alarms: Vec<Alarm> = Vec::new();
    let mut history: Vec<HistoryEvent> = Vec::new();
    let mut prefs: Vec<(String, String)> = Vec::new();

    let mut section = "";
    let mut expected: i64 = -1;
    let mut seen_end = false;
    for raw in lines {
        let line = raw.trim_end_matches('\r');
        if line == "end" {
            seen_end = true;
            break;
        }
        if let Some(v) = line.strip_prefix("exported_ms=") {
            exported_ms = v.parse().map_err(|_| "data de exportação inválida")?;
            continue;
        }
        if let Some(v) = line.strip_prefix("alarms=") {
            section = "alarms";
            expected = v.parse().map_err(|_| "contagem de alarmes inválida")?;
            continue;
        }
        if let Some(v) = line.strip_prefix("history=") {
            if section == "alarms" && alarms.len() as i64 != expected {
                return Err(format!(
                    "backup corrompido: esperava {} alarmes, veio {}",
                    expected,
                    alarms.len()
                ));
            }
            section = "history";
            expected = v.parse().map_err(|_| "contagem de histórico inválida")?;
            continue;
        }
        if let Some(v) = line.strip_prefix("prefs=") {
            if section == "history" && history.len() as i64 != expected {
                return Err(format!(
                    "backup corrompido: esperava {} eventos, veio {}",
                    expected,
                    history.len()
                ));
            }
            section = "prefs";
            expected = v.parse().map_err(|_| "contagem de ajustes inválida")?;
            continue;
        }
        if line.is_empty() {
            continue;
        }
        match section {
            "alarms" => alarms.push(
                Alarm::from_line(line).map_err(|e| format!("alarme inválido no backup: {}", e))?,
            ),
            "history" => history.push(
                HistoryEvent::from_line(line)
                    .map_err(|e| format!("evento inválido no backup: {}", e))?,
            ),
            "prefs" => {
                let (k, v) = line
                    .split_once('=')
                    .ok_or("ajuste inválido no backup")?;
                if k.is_empty()
                    || !k.chars()
                        .all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '.')
                {
                    return Err("chave de ajuste inválida no backup".into());
                }
                prefs.push((k.to_string(), decode(v)));
            }
            _ => return Err("backup corrompido: seção desconhecida".into()),
        }
    }
    if !seen_end {
        return Err("backup incompleto (sem marcador de fim)".into());
    }
    if section == "prefs" && prefs.len() as i64 != expected {
        return Err(format!(
            "backup corrompido: esperava {} ajustes, veio {}",
            expected,
            prefs.len()
        ));
    }
    if alarms.len() > 10_000 || history.len() > 100_000 {
        return Err("backup grande demais".into());
    }
    Ok(BackupData {
        exported_ms,
        alarms,
        history,
        prefs,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_alarms() -> Vec<Alarm> {
        (1..=3)
            .map(|i| Alarm {
                id: i,
                kind: KIND_ONCE,
                year: 2026,
                month: 12,
                day: 18 + i as u32,
                mask: 0,
                hour: 5,
                minute: 0,
                enabled: true,
                label: format!("Plantão {}", i),
                sound: String::new(),
                vibrate: true,
                vib_pattern: 1,
                gradual: true,
                snooze_minutes: 9,
                max_snoozes: 3,
                task: TASK_NONE,
                created_ms: 1000 * i,
                updated_ms: 2000 * i,
            })
            .collect()
    }

    #[test]
    fn roundtrip_counts_match() {
        let alarms = sample_alarms();
        let history = vec![HistoryEvent {
            id: 1,
            alarm_id: 1,
            scheduled_ms: 5000,
            fired_ms: 5100,
            action: ACTION_DISMISSED,
            snooze_count: 0,
            label: "Plantão\t1".into(),
        }];
        let prefs = vec![
            ("theme".to_string(), "dark".to_string()),
            ("default_label".to_string(), "Plantão 100%".to_string()),
        ];
        let text = export_backup(&alarms, &history, &prefs, 1_700_000_000_000);
        let back = import_backup(&text).unwrap();
        assert_eq!(back.alarms.len(), 3);
        assert_eq!(back.history.len(), 1);
        assert_eq!(back.prefs.len(), 2);
        assert_eq!(back.alarms, alarms);
        assert_eq!(back.history, history);
        assert_eq!(back.prefs, prefs);
        assert_eq!(back.exported_ms, 1_700_000_000_000);
    }

    #[test]
    fn empty_roundtrip() {
        let text = export_backup(&[], &[], &[], 42);
        let back = import_backup(&text).unwrap();
        assert_eq!(back.alarms.len(), 0);
        assert_eq!(back.history.len(), 0);
        assert_eq!(back.prefs.len(), 0);
    }

    #[test]
    fn corrupted_rejected() {
        assert!(import_backup("").is_err());
        assert!(import_backup("outro arquivo\nend\n").is_err());
        // contagem não bate
        let text = export_backup(&sample_alarms(), &[], &[], 1);
        let broken = text.replacen("alarms=3", "alarms=2", 1);
        assert!(import_backup(&broken).is_err());
        // sem fim
        let broken2 = text.replace("end\n", "");
        assert!(import_backup(&broken2).is_err());
        // alarme inválido dentro
        let broken3 = text.replacen("Plant", "Plant", 1).replace("\t5\t0\t1\t", "\t25\t0\t1\t");
        assert!(import_backup(&broken3).is_err());
    }
}
