//! Matemática de data/hora civil (calendário gregoriano), sem dependências.
//!
//! O núcleo trabalha em "tempo local": epoch_ms + offset_ms. A casca Kotlin
//! informa o offset atual do fuso (incluindo horário de verão, quando houver)
//! e reagenda tudo em mudanças de fuso/hora, então as decisões daqui são
//! sempre sobre o horário de parede que o usuário vê (ex.: 05:00 local).

pub const MS_PER_MINUTE: i64 = 60_000;
pub const MS_PER_HOUR: i64 = 3_600_000;
pub const MS_PER_DAY: i64 = 86_400_000;

/// Dias desde 1970-01-01 para uma data civil (algoritmo de Howard Hinnant).
pub fn days_from_civil(year: i64, month: u32, day: u32) -> i64 {
    let y = if month <= 2 { year - 1 } else { year };
    let era = if y >= 0 { y } else { y - 399 } / 400;
    let yoe = y - era * 400; // [0, 399]
    let mp = if month > 2 { month - 3 } else { month + 9 } as i64; // mar=0..fev=11
    let doy = (153 * mp + 2) / 5 + day as i64 - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe - 719_468
}

/// Data civil (ano, mês, dia) para dias desde 1970-01-01.
pub fn civil_from_days(z: i64) -> (i64, u32, u32) {
    let z = z + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097; // [0, 146096]
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365; // [0, 399]
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153; // mar=0..fev=11
    let d = (doy - (153 * mp + 2) / 5 + 1) as u32;
    let m = if mp < 10 { mp + 3 } else { mp - 9 } as u32;
    (if m <= 2 { y + 1 } else { y }, m, d)
}

pub fn is_leap(year: i64) -> bool {
    (year % 4 == 0 && year % 100 != 0) || year % 400 == 0
}

pub fn days_in_month(year: i64, month: u32) -> u32 {
    match month {
        1 | 3 | 5 | 7 | 8 | 10 | 12 => 31,
        4 | 6 | 9 | 11 => 30,
        2 => {
            if is_leap(year) {
                29
            } else {
                28
            }
        }
        _ => 0,
    }
}

/// Dia da semana: 0=domingo .. 6=sábado. 1970-01-01 foi quinta-feira (4).
pub fn weekday_from_days(days: i64) -> u32 {
    (days + 4).rem_euclid(7) as u32
}

pub fn weekday(year: i64, month: u32, day: u32) -> u32 {
    weekday_from_days(days_from_civil(year, month, day))
}

pub fn is_valid_date(year: i64, month: u32, day: u32) -> bool {
    (1970..=2100).contains(&year)
        && (1..=12).contains(&month)
        && day >= 1
        && day <= days_in_month(year, month)
}

/// Partes locais de um instante: (ano, mês, dia, hora, minuto, segundo, ms).
pub fn local_parts(epoch_ms: i64, offset_ms: i64) -> (i64, u32, u32, u32, u32, u32, u32) {
    let local = epoch_ms + offset_ms;
    let days = local.div_euclid(MS_PER_DAY);
    let tod = local.rem_euclid(MS_PER_DAY);
    let (y, m, d) = civil_from_days(days);
    let hour = (tod / MS_PER_HOUR) as u32;
    let minute = ((tod % MS_PER_HOUR) / MS_PER_MINUTE) as u32;
    let second = ((tod % MS_PER_MINUTE) / 1000) as u32;
    let ms = (tod % 1000) as u32;
    (y, m, d, hour, minute, second, ms)
}

/// Instante (epoch ms) de uma data/hora local.
pub fn epoch_from_local(
    year: i64,
    month: u32,
    day: u32,
    hour: u32,
    minute: u32,
    offset_ms: i64,
) -> i64 {
    days_from_civil(year, month, day) * MS_PER_DAY
        + hour as i64 * MS_PER_HOUR
        + minute as i64 * MS_PER_MINUTE
        - offset_ms
}

/// Dia local (dias desde epoch) de um instante.
pub fn local_day(epoch_ms: i64, offset_ms: i64) -> i64 {
    (epoch_ms + offset_ms).div_euclid(MS_PER_DAY)
}

/// Soma meses a (ano, mês), normalizando. delta pode ser negativo.
pub fn add_months(year: i64, month: u32, delta: i64) -> (i64, u32) {
    let total = year * 12 + (month as i64 - 1) + delta;
    (total.div_euclid(12), (total.rem_euclid(12) + 1) as u32)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn known_dates() {
        assert_eq!(days_from_civil(1970, 1, 1), 0);
        assert_eq!(civil_from_days(0), (1970, 1, 1));
        assert_eq!(weekday(1970, 1, 1), 4); // quinta
        // 2026-12-17 é quinta-feira
        assert_eq!(weekday(2026, 12, 17), 4);
        // 2026-12-19 sábado, 22 terça, 23 quarta (plantões dele)
        assert_eq!(weekday(2026, 12, 19), 6);
        assert_eq!(weekday(2026, 12, 22), 2);
        assert_eq!(weekday(2026, 12, 23), 3);
        // 2024-02-29 existe (bissexto), 2026-02-29 não
        assert!(is_valid_date(2024, 2, 29));
        assert!(!is_valid_date(2026, 2, 29));
        assert!(!is_valid_date(2100, 2, 29)); // 2100 não é bissexto
        assert!(is_valid_date(2000, 2, 29));
    }

    #[test]
    fn roundtrip_civil() {
        for z in -20_000..60_000 {
            let (y, m, d) = civil_from_days(z);
            assert_eq!(days_from_civil(y, m, d), z, "dia {}", z);
            assert!((1..=12).contains(&m) && d >= 1 && d <= days_in_month(y, m));
        }
    }

    #[test]
    fn month_lengths_and_leap() {
        assert_eq!(days_in_month(2026, 12), 31);
        assert_eq!(days_in_month(2026, 11), 30);
        assert_eq!(days_in_month(2024, 2), 29);
        assert_eq!(days_in_month(2026, 2), 28);
        assert_eq!(days_in_month(2026, 13), 0);
    }

    #[test]
    fn local_epoch_roundtrip() {
        let offset = -3 * MS_PER_HOUR; // Americana/SP
        let epoch = epoch_from_local(2026, 12, 19, 5, 0, offset);
        assert_eq!(local_parts(epoch, offset), (2026, 12, 19, 5, 0, 0, 0));
        // 05:00 em -03:00 = 08:00 UTC
        assert_eq!(local_parts(epoch, 0).3, 8);
        // virada de dia/mês/ano
        let e2 = epoch_from_local(2027, 1, 1, 0, 0, offset);
        assert_eq!(local_parts(e2 - 1, offset), (2026, 12, 31, 23, 59, 59, 999));
    }

    #[test]
    fn add_months_normalizes() {
        assert_eq!(add_months(2026, 12, 1), (2027, 1));
        assert_eq!(add_months(2026, 1, -1), (2025, 12));
        assert_eq!(add_months(2026, 6, 24), (2028, 6));
        assert_eq!(add_months(2026, 6, -25), (2024, 5));
    }
}
