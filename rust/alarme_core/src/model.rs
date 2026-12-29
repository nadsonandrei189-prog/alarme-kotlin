//! Modelo de dados e protocolo de linhas entre a casca Kotlin e o núcleo.
//!
//! Cada alarme/evento viaja como uma linha com campos separados por `\t`.
//! Campos de texto livre (rótulo, URI do som) são percent-encoded para nunca
//! quebrarem o protocolo. A casca Kotlin usa exatamente o mesmo formato no
//! SQLite e no arquivo de backup (o formato é dono do núcleo Rust).

pub const KIND_ONCE: i64 = 0; // data específica (calendário)
pub const KIND_WEEKLY: i64 = 1; // repete nos dias da semana da máscara

pub const TASK_NONE: i64 = 0;
pub const TASK_SHAKE: i64 = 1;
pub const TASK_MATH: i64 = 2;
pub const TASK_STEPS: i64 = 3;

pub const ACTION_DISMISSED: i64 = 0;
pub const ACTION_SNOOZED: i64 = 1;
pub const ACTION_MISSED: i64 = 2;

#[derive(Debug, Clone, PartialEq)]
pub struct Alarm {
    pub id: i64,
    pub kind: i64,
    pub year: i64,
    pub month: u32,
    pub day: u32,
    /// Máscara de dias da semana para KIND_WEEKLY: bit 0=domingo .. 6=sábado.
    pub mask: u32,
    pub hour: u32,
    pub minute: u32,
    pub enabled: bool,
    pub label: String,
    /// URI do som escolhido; vazio = toque de alarme padrão do sistema.
    pub sound: String,
    pub vibrate: bool,
    /// 0=curta, 1=forte, 2=pulsos.
    pub vib_pattern: i64,
    pub gradual: bool,
    pub snooze_minutes: i64,
    pub max_snoozes: i64,
    pub task: i64,
    pub created_ms: i64,
    pub updated_ms: i64,
}

impl Alarm {
    pub fn validate(&self) -> Result<(), String> {
        if self.hour > 23 || self.minute > 59 {
            return Err("hora inválida".into());
        }
        match self.kind {
            KIND_ONCE => {
                if !crate::time::is_valid_date(self.year, self.month, self.day) {
                    return Err("data inválida".into());
                }
            }
            KIND_WEEKLY => {
                if self.mask == 0 || self.mask > 0x7F {
                    return Err("máscara de dias inválida".into());
                }
            }
            _ => return Err("tipo de alarme inválido".into()),
        }
        if !(1..=60).contains(&self.snooze_minutes) {
            return Err("soneca inválida".into());
        }
        if !(0..=20).contains(&self.max_snoozes) {
            return Err("máximo de sonecas inválido".into());
        }
        if !(0..=3).contains(&self.task) || !(0..=2).contains(&self.vib_pattern) {
            return Err("opção inválida".into());
        }
        Ok(())
    }

    pub fn to_line(&self) -> String {
        [
            self.id.to_string(),
            self.kind.to_string(),
            self.year.to_string(),
            self.month.to_string(),
            self.day.to_string(),
            self.mask.to_string(),
            self.hour.to_string(),
            self.minute.to_string(),
            bool_str(self.enabled),
            encode(&self.label),
            encode(&self.sound),
            bool_str(self.vibrate),
            self.vib_pattern.to_string(),
            bool_str(self.gradual),
            self.snooze_minutes.to_string(),
            self.max_snoozes.to_string(),
            self.task.to_string(),
            self.created_ms.to_string(),
            self.updated_ms.to_string(),
        ]
        .join("\t")
    }

    pub fn from_line(line: &str) -> Result<Alarm, String> {
        let f: Vec<&str> = line.split('\t').collect();
        if f.len() != 19 {
            return Err(format!("alarme com {} campos", f.len()));
        }
        let alarm = Alarm {
            id: parse_i64(f[0])?,
            kind: parse_i64(f[1])?,
            year: parse_i64(f[2])?,
            month: parse_u32(f[3])?,
            day: parse_u32(f[4])?,
            mask: parse_u32(f[5])?,
            hour: parse_u32(f[6])?,
            minute: parse_u32(f[7])?,
            enabled: parse_bool(f[8])?,
            label: decode(f[9]),
            sound: decode(f[10]),
            vibrate: parse_bool(f[11])?,
            vib_pattern: parse_i64(f[12])?,
            gradual: parse_bool(f[13])?,
            snooze_minutes: parse_i64(f[14])?,
            max_snoozes: parse_i64(f[15])?,
            task: parse_i64(f[16])?,
            created_ms: parse_i64(f[17])?,
            updated_ms: parse_i64(f[18])?,
        };
        alarm.validate()?;
        Ok(alarm)
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct HistoryEvent {
    pub id: i64,
    pub alarm_id: i64,
    pub scheduled_ms: i64,
    pub fired_ms: i64,
    pub action: i64,
    pub snooze_count: i64,
    pub label: String,
}

impl HistoryEvent {
    pub fn to_line(&self) -> String {
        [
            self.id.to_string(),
            self.alarm_id.to_string(),
            self.scheduled_ms.to_string(),
            self.fired_ms.to_string(),
            self.action.to_string(),
            self.snooze_count.to_string(),
            encode(&self.label),
        ]
        .join("\t")
    }

    pub fn from_line(line: &str) -> Result<HistoryEvent, String> {
        let f: Vec<&str> = line.split('\t').collect();
        if f.len() != 7 {
            return Err(format!("evento com {} campos", f.len()));
        }
        let action = parse_i64(f[4])?;
        if !(0..=2).contains(&action) {
            return Err("ação inválida".into());
        }
        Ok(HistoryEvent {
            id: parse_i64(f[0])?,
            alarm_id: parse_i64(f[1])?,
            scheduled_ms: parse_i64(f[2])?,
            fired_ms: parse_i64(f[3])?,
            action,
            snooze_count: parse_i64(f[5])?,
            label: decode(f[6]),
        })
    }
}

pub fn parse_alarms(text: &str) -> Vec<Alarm> {
    text.lines()
        .filter(|l| !l.trim().is_empty())
        .filter_map(|l| Alarm::from_line(l).ok())
        .collect()
}

pub fn parse_events(text: &str) -> Vec<HistoryEvent> {
    text.lines()
        .filter(|l| !l.trim().is_empty())
        .filter_map(|l| HistoryEvent::from_line(l).ok())
        .collect()
}

fn bool_str(b: bool) -> String {
    if b { "1".into() } else { "0".into() }
}

fn parse_bool(s: &str) -> Result<bool, String> {
    match s {
        "1" => Ok(true),
        "0" => Ok(false),
        _ => Err(format!("booleano inválido: {}", s)),
    }
}

fn parse_i64(s: &str) -> Result<i64, String> {
    s.trim()
        .parse::<i64>()
        .map_err(|_| format!("número inválido: {}", s))
}

fn parse_u32(s: &str) -> Result<u32, String> {
    s.trim()
        .parse::<u32>()
        .map_err(|_| format!("número inválido: {}", s))
}

/// Percent-encoding mínimo: escapa %, tab, quebra de linha e retorno.
pub fn encode(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    for c in text.chars() {
        match c {
            '%' => out.push_str("%25"),
            '\t' => out.push_str("%09"),
            '\n' => out.push_str("%0A"),
            '\r' => out.push_str("%0D"),
            _ => out.push(c),
        }
    }
    out
}

pub fn decode(text: &str) -> String {
    let bytes = text.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(v) = u8::from_str_radix(&text[i + 1..i + 3], 16) {
                out.push(v);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample() -> Alarm {
        Alarm {
            id: 7,
            kind: KIND_ONCE,
            year: 2026,
            month: 12,
            day: 19,
            mask: 0,
            hour: 5,
            minute: 0,
            enabled: true,
            label: "Plantão\tnoite\n100%".into(),
            sound: "content://media/external/audio/media/42".into(),
            vibrate: true,
            vib_pattern: 1,
            gradual: true,
            snooze_minutes: 9,
            max_snoozes: 3,
            task: TASK_MATH,
            created_ms: 1_700_000_000_000,
            updated_ms: 1_700_000_100_000,
        }
    }

    #[test]
    fn alarm_line_roundtrip() {
        let a = sample();
        let back = Alarm::from_line(&a.to_line()).unwrap();
        assert_eq!(a, back);
    }

    #[test]
    fn event_line_roundtrip() {
        let e = HistoryEvent {
            id: 3,
            alarm_id: 7,
            scheduled_ms: 1_700_000_000_000,
            fired_ms: 1_700_000_001_000,
            action: ACTION_SNOOZED,
            snooze_count: 2,
            label: "Plantão".into(),
        };
        assert_eq!(HistoryEvent::from_line(&e.to_line()).unwrap(), e);
    }

    #[test]
    fn invalid_lines_rejected() {
        assert!(Alarm::from_line("1\t2\t3").is_err());
        let mut a = sample();
        a.hour = 24;
        assert!(Alarm::from_line(&a.to_line()).is_err());
        a = sample();
        a.kind = KIND_WEEKLY;
        a.mask = 0;
        assert!(Alarm::from_line(&a.to_line()).is_err());
        a.mask = 0x7F;
        assert!(Alarm::from_line(&a.to_line()).is_ok());
        // parse_alarms ignora linhas ruins sem derrubar as boas
        let text = format!("{}\nlixo\n{}", sample().to_line(), sample().to_line());
        assert_eq!(parse_alarms(&text).len(), 2);
    }

    #[test]
    fn encode_decode() {
        for s in ["", "simples", "a\tb\nc\rd", "100% çãõ", "%09 já escapado"] {
            assert_eq!(decode(&encode(s)), s);
        }
    }
}
