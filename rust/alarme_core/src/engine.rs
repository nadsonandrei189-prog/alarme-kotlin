//! Decisões do núcleo: próximo disparo, plano de agendamento, grade do
//! calendário, contagem regressiva, soneca, pós-disparo e estatísticas.
//! Tudo função pura — a casca Kotlin só executa (AlarmManager, som, tela).

use crate::model::*;
use crate::time::*;

/// Próximo disparo de um alarme a partir de `now_ms` (estritamente futuro,
/// com tolerância de 1s para não perder o alarme do minuto atual ao salvar).
/// Retorna None se desligado ou se for data única já passada.
pub fn next_trigger(alarm: &Alarm, now_ms: i64, offset_ms: i64) -> Option<i64> {
    if !alarm.enabled {
        return None;
    }
    match alarm.kind {
        KIND_ONCE => {
            let t = epoch_from_local(
                alarm.year,
                alarm.month,
                alarm.day,
                alarm.hour,
                alarm.minute,
                offset_ms,
            );
            if t > now_ms - 1000 {
                Some(t.max(now_ms + 1000))
            } else {
                None
            }
        }
        KIND_WEEKLY => {
            let today = local_day(now_ms, offset_ms);
            for delta in 0..8 {
                let day = today + delta;
                let wd = weekday_from_days(day);
                if alarm.mask & (1 << wd) == 0 {
                    continue;
                }
                let (y, m, d) = civil_from_days(day);
                let t = epoch_from_local(y, m, d, alarm.hour, alarm.minute, offset_ms);
                if t > now_ms - 1000 {
                    return Some(t.max(now_ms + 1000));
                }
            }
            None
        }
        _ => None,
    }
}

/// O alarme dispara neste dia local? (para marcadores do calendário)
/// Retorna Some(hora, minuto) do disparo naquele dia.
pub fn fires_on(alarm: &Alarm, year: i64, month: u32, day: u32) -> bool {
    match alarm.kind {
        KIND_ONCE => alarm.year == year && alarm.month == month && alarm.day == day,
        KIND_WEEKLY => alarm.mask & (1 << weekday(year, month, day)) != 0,
        _ => false,
    }
}

/// Plano de agendamento: (id, trigger_ms) de cada alarme ligado com futuro,
/// ordenado por disparo. O primeiro é o próximo alarme.
pub fn scheduling_plan(alarms: &[Alarm], now_ms: i64, offset_ms: i64) -> Vec<(i64, i64)> {
    let mut plan: Vec<(i64, i64)> = alarms
        .iter()
        .filter_map(|a| next_trigger(a, now_ms, offset_ms).map(|t| (a.id, t)))
        .collect();
    plan.sort_by_key(|&(_, t)| t);
    plan
}

/// Contagem regressiva em pt-BR curto: "agora", "em 5 min", "em 2 h 15 min",
/// "em 1 d 20 h", "em 3 d". Arredonda para cima nos minutos.
pub fn countdown_text(trigger_ms: i64, now_ms: i64) -> String {
    let diff = trigger_ms - now_ms;
    if diff <= 30_000 {
        return "agora".into();
    }
    let total_min = (diff + MS_PER_MINUTE - 1) / MS_PER_MINUTE;
    let days = total_min / (24 * 60);
    let hours = (total_min % (24 * 60)) / 60;
    let mins = total_min % 60;
    if days >= 2 {
        if hours > 0 {
            format!("em {} d {} h", days, hours)
        } else {
            format!("em {} d", days)
        }
    } else if days == 1 {
        if hours > 0 {
            format!("em 1 d {} h", hours)
        } else {
            "em 1 d".into()
        }
    } else if hours > 0 {
        if mins > 0 {
            format!("em {} h {} min", hours, mins)
        } else {
            format!("em {} h", hours)
        }
    } else {
        format!("em {} min", total_min.max(1))
    }
}

// ---------------------------------------------------------------------------
// Calendário
// ---------------------------------------------------------------------------

pub const CELL_IN_MONTH: u32 = 1;
pub const CELL_TODAY: u32 = 2;
pub const CELL_PAST: u32 = 4;
pub const CELL_HAS_ENABLED: u32 = 8;
pub const CELL_HAS_DISABLED: u32 = 16;

#[derive(Debug, Clone, PartialEq)]
pub struct CalendarCell {
    pub year: i64,
    pub month: u32,
    pub day: u32,
    pub flags: u32,
    pub alarm_count: u32,
    /// Horário do primeiro alarme do dia (hora, minuto); (-1, -1) se nenhum.
    pub first_hour: i64,
    pub first_minute: i64,
}

/// Grade de 6 semanas (42 células), domingo primeiro, incluindo dias dos
/// meses vizinhos para fechar as semanas.
pub fn calendar_month(
    year: i64,
    month: u32,
    alarms: &[Alarm],
    today: (i64, u32, u32),
) -> Vec<CalendarCell> {
    let first = days_from_civil(year, month, 1);
    let start = first - weekday_from_days(first) as i64;
    let today_days = days_from_civil(today.0, today.1, today.2);
    let mut cells = Vec::with_capacity(42);
    for i in 0..42 {
        let days = start + i;
        let (y, m, d) = civil_from_days(days);
        let mut flags = 0u32;
        if y == year && m == month {
            flags |= CELL_IN_MONTH;
        }
        if days == today_days {
            flags |= CELL_TODAY;
        }
        if days < today_days {
            flags |= CELL_PAST;
        }
        let mut count = 0u32;
        let mut first_time: Option<(u32, u32)> = None;
        for a in alarms {
            if fires_on(a, y, m, d) {
                count += 1;
                if a.enabled {
                    flags |= CELL_HAS_ENABLED;
                } else {
                    flags |= CELL_HAS_DISABLED;
                }
                let t = (a.hour, a.minute);
                if first_time.map_or(true, |f| t < f) {
                    first_time = Some(t);
                }
            }
        }
        let (fh, fm) = match first_time {
            Some((h, mi)) => (h as i64, mi as i64),
            None => (-1, -1),
        };
        cells.push(CalendarCell {
            year: y,
            month: m,
            day: d,
            flags,
            alarm_count: count,
            first_hour: fh,
            first_minute: fm,
        });
    }
    cells
}

// ---------------------------------------------------------------------------
// Soneca e pós-disparo
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, PartialEq)]
pub struct SnoozeDecision {
    pub can_snooze: bool,
    pub trigger_ms: i64,
    pub remaining: i64,
}

/// Decide a soneca: respeita o máximo configurado (0 = soneca desligada).
pub fn snooze_decision(
    alarm: &Alarm,
    snoozes_used: i64,
    now_ms: i64,
) -> SnoozeDecision {
    if alarm.max_snoozes <= 0 || snoozes_used >= alarm.max_snoozes {
        return SnoozeDecision {
            can_snooze: false,
            trigger_ms: 0,
            remaining: 0,
        };
    }
    SnoozeDecision {
        can_snooze: true,
        trigger_ms: now_ms + alarm.snooze_minutes * MS_PER_MINUTE,
        remaining: alarm.max_snoozes - snoozes_used - 1,
    }
}

#[derive(Debug, Clone, PartialEq)]
pub struct AfterFireDecision {
    /// Alarme de data única deve ser desligado depois de tocar.
    pub disable: bool,
    /// Próximo disparo (repetição semanal), se houver.
    pub next_ms: Option<i64>,
}

pub fn after_fire(alarm: &Alarm, fired_ms: i64, offset_ms: i64) -> AfterFireDecision {
    match alarm.kind {
        KIND_ONCE => AfterFireDecision {
            disable: true,
            next_ms: None,
        },
        _ => AfterFireDecision {
            disable: false,
            // a partir de 1 minuto depois do disparo, para não repetir o mesmo
            next_ms: next_trigger(alarm, fired_ms + MS_PER_MINUTE, offset_ms),
        },
    }
}

/// O alarme deveria ter tocado e foi perdido? (aparelho desligado, etc.)
/// Janela: disparos de até `window_ms` atrás ainda tocam ao religar;
/// mais antigos que isso viram "perdido".
pub fn missed_decision(scheduled_ms: i64, now_ms: i64, window_ms: i64) -> i64 {
    // 0 = ainda vai tocar / tocar agora, 1 = perdido
    if now_ms - scheduled_ms > window_ms {
        1
    } else {
        0
    }
}

// ---------------------------------------------------------------------------
// Estatísticas
// ---------------------------------------------------------------------------

#[derive(Debug, Clone, PartialEq)]
pub struct Stats {
    pub dismissed: i64,
    pub snoozed: i64,
    pub missed: i64,
    pub total_rings: i64,
    /// Dias seguidos acordando sem soneca nem perda (contando de hoje/ontem).
    pub streak: i64,
    /// Últimos 14 dias: (desligados, sonecas, perdidos) por dia, antigo→novo.
    pub last14: Vec<(i64, i64, i64)>,
}

pub fn statistics(events: &[HistoryEvent], now_ms: i64, offset_ms: i64) -> Stats {
    let mut dismissed = 0;
    let mut snoozed = 0;
    let mut missed = 0;
    for e in events {
        match e.action {
            ACTION_DISMISSED => dismissed += 1,
            ACTION_SNOOZED => snoozed += 1,
            ACTION_MISSED => missed += 1,
            _ => {}
        }
    }
    let today = local_day(now_ms, offset_ms);
    // série de 14 dias
    let mut last14 = vec![(0i64, 0i64, 0i64); 14];
    for e in events {
        let day = local_day(e.fired_ms, offset_ms);
        let idx = day - (today - 13);
        if (0..14).contains(&idx) {
            let slot = &mut last14[idx as usize];
            match e.action {
                ACTION_DISMISSED => slot.0 += 1,
                ACTION_SNOOZED => slot.1 += 1,
                ACTION_MISSED => slot.2 += 1,
                _ => {}
            }
        }
    }
    // sequência: dias consecutivos (terminando hoje ou ontem) com pelo menos
    // um desligar e nenhuma soneca/perda naquele dia
    let day_ok = |day: i64| -> Option<bool> {
        let mut has_dismiss = false;
        let mut has_bad = false;
        for e in events {
            if local_day(e.fired_ms, offset_ms) == day {
                match e.action {
                    ACTION_DISMISSED => has_dismiss = true,
                    ACTION_SNOOZED | ACTION_MISSED => has_bad = true,
                    _ => {}
                }
            }
        }
        if !has_dismiss && !has_bad {
            None // dia sem alarme: não quebra nem conta
        } else {
            Some(has_dismiss && !has_bad)
        }
    };
    let mut streak = 0i64;
    let mut day = today;
    // se hoje ainda não teve alarme, começa de ontem
    if day_ok(day).is_none() {
        day -= 1;
    }
    loop {
        match day_ok(day) {
            Some(true) => {
                streak += 1;
                day -= 1;
            }
            Some(false) => break,
            None => {
                day -= 1;
                // para não andar para sempre em histórico vazio
                if today - day > 366 {
                    break;
                }
            }
        }
        if today - day > 366 {
            break;
        }
    }
    Stats {
        dismissed,
        snoozed,
        missed,
        total_rings: dismissed + snoozed + missed,
        streak,
        last14,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const OFFSET: i64 = -3 * MS_PER_HOUR;

    fn once(y: i64, m: u32, d: u32, h: u32, min: u32) -> Alarm {
        Alarm {
            id: 1,
            kind: KIND_ONCE,
            year: y,
            month: m,
            day: d,
            mask: 0,
            hour: h,
            minute: min,
            enabled: true,
            label: "Plantão".into(),
            sound: String::new(),
            vibrate: true,
            vib_pattern: 1,
            gradual: true,
            snooze_minutes: 9,
            max_snoozes: 3,
            task: TASK_NONE,
            created_ms: 0,
            updated_ms: 0,
        }
    }

    fn weekly(mask: u32, h: u32, min: u32) -> Alarm {
        let mut a = once(2026, 1, 1, h, min);
        a.kind = KIND_WEEKLY;
        a.mask = mask;
        a
    }

    #[test]
    fn next_once_future_and_past() {
        // agora: 2026-12-17 08:45 local
        let now = epoch_from_local(2026, 12, 17, 8, 45, OFFSET);
        let a = once(2026, 12, 19, 5, 0);
        assert_eq!(
            next_trigger(&a, now, OFFSET),
            Some(epoch_from_local(2026, 12, 19, 5, 0, OFFSET))
        );
        // hoje mais cedo já passou
        let b = once(2026, 12, 17, 5, 0);
        assert_eq!(next_trigger(&b, now, OFFSET), None);
        // hoje mais tarde
        let c = once(2026, 12, 17, 22, 30);
        assert_eq!(
            next_trigger(&c, now, OFFSET),
            Some(epoch_from_local(2026, 12, 17, 22, 30, OFFSET))
        );
        // desligado nunca dispara
        let mut d = once(2026, 12, 19, 5, 0);
        d.enabled = false;
        assert_eq!(next_trigger(&d, now, OFFSET), None);
        // exatamente agora: dispara já (tolerância)
        let e = once(2026, 12, 17, 8, 45);
        assert!(next_trigger(&e, now, OFFSET).is_some());
    }

    #[test]
    fn next_weekly() {
        // 2026-12-17 quinta 08:45; máscara seg+qua+sex (bits 1,3,5)
        let now = epoch_from_local(2026, 12, 17, 8, 45, OFFSET);
        let a = weekly(0b0101010, 5, 0);
        // próximo é sexta 18/12 05:00
        assert_eq!(
            next_trigger(&a, now, OFFSET),
            Some(epoch_from_local(2026, 12, 18, 5, 0, OFFSET))
        );
        // toda quinta 05:00 já passou hoje -> próxima quinta 24/12
        let b = weekly(1 << 4, 5, 0);
        assert_eq!(
            next_trigger(&b, now, OFFSET),
            Some(epoch_from_local(2026, 12, 24, 5, 0, OFFSET))
        );
        // toda quinta 09:00 ainda é hoje
        let c = weekly(1 << 4, 9, 0);
        assert_eq!(
            next_trigger(&c, now, OFFSET),
            Some(epoch_from_local(2026, 12, 17, 9, 0, OFFSET))
        );
        // virada de ano: 2026-12-31 quinta 23:00, máscara sexta
        let now2 = epoch_from_local(2026, 12, 31, 23, 0, OFFSET);
        let d = weekly(1 << 5, 5, 0);
        assert_eq!(
            next_trigger(&d, now2, OFFSET),
            Some(epoch_from_local(2027, 1, 1, 5, 0, OFFSET))
        );
    }

    #[test]
    fn plan_sorted_and_filtered() {
        let now = epoch_from_local(2026, 12, 17, 8, 45, OFFSET);
        let mut a = once(2026, 12, 22, 5, 0);
        a.id = 2;
        let mut b = once(2026, 12, 19, 5, 0);
        b.id = 1;
        let mut c = once(2026, 12, 20, 5, 0);
        c.id = 3;
        c.enabled = false;
        let mut d = once(2026, 12, 10, 5, 0); // passado
        d.id = 4;
        let plan = scheduling_plan(&[a, b, c, d], now, OFFSET);
        assert_eq!(plan.len(), 2);
        assert_eq!(plan[0].0, 1);
        assert_eq!(plan[1].0, 2);
    }

    #[test]
    fn countdown_formats() {
        let now = 1_000_000_000_000;
        assert_eq!(countdown_text(now + 10_000, now), "agora");
        assert_eq!(countdown_text(now + 5 * MS_PER_MINUTE, now), "em 5 min");
        assert_eq!(
            countdown_text(now + 2 * MS_PER_HOUR + 15 * MS_PER_MINUTE, now),
            "em 2 h 15 min"
        );
        assert_eq!(countdown_text(now + 3 * MS_PER_HOUR, now), "em 3 h");
        // o caso do print dele: em 1 d 20 h
        assert_eq!(
            countdown_text(now + MS_PER_DAY + 20 * MS_PER_HOUR, now),
            "em 1 d 20 h"
        );
        assert_eq!(countdown_text(now + 3 * MS_PER_DAY, now), "em 3 d");
        assert_eq!(
            countdown_text(now + 3 * MS_PER_DAY + 4 * MS_PER_HOUR, now),
            "em 3 d 4 h"
        );
    }

    #[test]
    fn calendar_december_2026() {
        // dezembro/2026: dia 1 é terça; grade começa domingo 29/11
        let alarms = vec![
            once(2026, 12, 19, 5, 0),
            once(2026, 12, 22, 5, 0),
            once(2026, 12, 23, 5, 0),
        ];
        let cells = calendar_month(2026, 12, &alarms, (2026, 12, 17));
        assert_eq!(cells.len(), 42);
        assert_eq!((cells[0].month, cells[0].day), (11, 29));
        assert_eq!(cells[0].flags & CELL_IN_MONTH, 0);
        // dia 17 é hoje
        let today = cells.iter().find(|c| c.day == 17 && c.month == 12).unwrap();
        assert!(today.flags & CELL_TODAY != 0);
        assert_eq!(today.flags & CELL_PAST, 0);
        // dia 16 passado
        let past = cells.iter().find(|c| c.day == 16 && c.month == 12).unwrap();
        assert!(past.flags & CELL_PAST != 0);
        // plantões marcados
        for d in [19u32, 22, 23] {
            let c = cells.iter().find(|c| c.day == d && c.month == 12).unwrap();
            assert!(c.flags & CELL_HAS_ENABLED != 0, "dia {}", d);
            assert_eq!(c.alarm_count, 1);
            assert_eq!((c.first_hour, c.first_minute), (5, 0));
        }
        // 31 dias no mês
        assert_eq!(
            cells.iter().filter(|c| c.flags & CELL_IN_MONTH != 0).count(),
            31
        );
        // semanas domingo->sábado: primeira célula é domingo
        assert_eq!(weekday(cells[0].year, cells[0].month, cells[0].day), 0);
        assert_eq!(weekday(cells[41].year, cells[41].month, cells[41].day), 6);
    }

    #[test]
    fn calendar_february_leap() {
        let cells = calendar_month(2024, 2, &[], (2024, 2, 10));
        assert_eq!(
            cells.iter().filter(|c| c.flags & CELL_IN_MONTH != 0).count(),
            29
        );
        let cells = calendar_month(2026, 2, &[], (2026, 2, 10));
        assert_eq!(
            cells.iter().filter(|c| c.flags & CELL_IN_MONTH != 0).count(),
            28
        );
    }

    #[test]
    fn snooze_rules() {
        let a = once(2026, 12, 19, 5, 0);
        let now = 1_000_000;
        let d = snooze_decision(&a, 0, now);
        assert!(d.can_snooze);
        assert_eq!(d.trigger_ms, now + 9 * MS_PER_MINUTE);
        assert_eq!(d.remaining, 2);
        assert!(snooze_decision(&a, 2, now).can_snooze);
        assert!(!snooze_decision(&a, 3, now).can_snooze);
        let mut b = a.clone();
        b.max_snoozes = 0;
        assert!(!snooze_decision(&b, 0, now).can_snooze);
    }

    #[test]
    fn after_fire_rules() {
        let a = once(2026, 12, 19, 5, 0);
        let fired = epoch_from_local(2026, 12, 19, 5, 0, OFFSET);
        let d = after_fire(&a, fired, OFFSET);
        assert!(d.disable);
        assert_eq!(d.next_ms, None);
        // semanal toda quinta: depois de tocar, próxima é 7 dias depois
        let w = weekly(1 << 4, 5, 0);
        let fired2 = epoch_from_local(2026, 12, 17, 5, 0, OFFSET);
        let d2 = after_fire(&w, fired2, OFFSET);
        assert!(!d2.disable);
        assert_eq!(
            d2.next_ms,
            Some(epoch_from_local(2026, 12, 24, 5, 0, OFFSET))
        );
    }

    #[test]
    fn missed_window() {
        let sched = 1_000_000_000;
        assert_eq!(missed_decision(sched, sched + 5 * MS_PER_MINUTE, 30 * MS_PER_MINUTE), 0);
        assert_eq!(missed_decision(sched, sched + 2 * MS_PER_HOUR, 30 * MS_PER_MINUTE), 1);
    }

    #[test]
    fn stats_counts_streak_series() {
        let now = epoch_from_local(2026, 12, 17, 9, 0, OFFSET);
        let ev = |day: u32, action: i64| HistoryEvent {
            id: 0,
            alarm_id: 1,
            scheduled_ms: epoch_from_local(2026, 12, day, 5, 0, OFFSET),
            fired_ms: epoch_from_local(2026, 12, day, 5, 0, OFFSET),
            action,
            snooze_count: 0,
            label: String::new(),
        };
        // 15,16,17 desligou direto; 14 teve soneca
        let events = vec![
            ev(14, ACTION_SNOOZED),
            ev(14, ACTION_DISMISSED),
            ev(15, ACTION_DISMISSED),
            ev(16, ACTION_DISMISSED),
            ev(17, ACTION_DISMISSED),
        ];
        let s = statistics(&events, now, OFFSET);
        assert_eq!(s.dismissed, 4);
        assert_eq!(s.snoozed, 1);
        assert_eq!(s.missed, 0);
        assert_eq!(s.total_rings, 5);
        assert_eq!(s.streak, 3);
        assert_eq!(s.last14.len(), 14);
        assert_eq!(s.last14[13], (1, 0, 0)); // hoje
        assert_eq!(s.last14[10], (1, 1, 0)); // dia 14
        // vazio não quebra
        let s0 = statistics(&[], now, OFFSET);
        assert_eq!(s0.streak, 0);
        assert_eq!(s0.total_rings, 0);
    }
}
