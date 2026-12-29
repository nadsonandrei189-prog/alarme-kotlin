//! Ponte JNI mínima e segura entre a casca Kotlin e o núcleo Rust.
//!
//! Protocolo: strings UTF-8 com linhas separadas por `\n` e campos por `\t`.
//! Toda função captura panic (`catch_unwind`) — nada atravessa a fronteira
//! FFI. O núcleo é sem estado: a casca guarda os dados (SQLite) e pede as
//! decisões; o Rust decide, o Kotlin executa.

use crate::backup::{export_backup, import_backup};
use crate::engine::*;
use crate::model::*;
use jni::objects::{JClass, JString};
use jni::sys::{jint, jlong, jstring};
use jni::JNIEnv;
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::ptr;

fn read_string(env: &mut JNIEnv, value: &JString) -> String {
    if value.is_null() {
        return String::new();
    }
    match env.get_string(value) {
        Ok(java_str) => java_str.to_string_lossy().into_owned(),
        Err(_) => String::new(),
    }
}

fn return_string(env: &JNIEnv, text: &str) -> jstring {
    match env.new_string(text) {
        Ok(value) => value.into_raw(),
        Err(_) => ptr::null_mut(),
    }
}

/// Plano de agendamento.
/// Saída: 1ª linha "NEXT\t<id>\t<triggerMs>" ou "NEXT\tnone";
/// depois uma linha "<id>\t<triggerMs>" por alarme agendável.
#[no_mangle]
pub extern "system" fn Java_com_nadson_alarme_RustCore_nativePlan(
    mut env: JNIEnv,
    _class: JClass,
    alarms_text: JString,
    now_ms: jlong,
    offset_ms: jlong,
) -> jstring {
    let text = read_string(&mut env, &alarms_text);
    let result = catch_unwind(AssertUnwindSafe(|| {
        let alarms = parse_alarms(&text);
        let plan = scheduling_plan(&alarms, now_ms, offset_ms);
        let mut out = String::new();
        match plan.first() {
            Some((id, trigger)) => out.push_str(&format!("NEXT\t{}\t{}\n", id, trigger)),
            None => out.push_str("NEXT\tnone\n"),
        }
        for (id, trigger) in plan {
            out.push_str(&format!("{}\t{}\n", id, trigger));
        }
        out
    }))
    .unwrap_or_else(|_| "NEXT\tnone\n".to_string());
    return_string(&env, &result)
}

/// Grade do mês: 42 linhas "ano\tmês\tdia\tflags\tqtd\tprimeiraHora\tprimeiroMinuto".
#[no_mangle]
pub extern "system" fn Java_com_nadson_alarme_RustCore_nativeCalendar(
    mut env: JNIEnv,
    _class: JClass,
    year: jint,
    month: jint,
    alarms_text: JString,
    today_year: jint,
    today_month: jint,
    today_day: jint,
) -> jstring {
    let text = read_string(&mut env, &alarms_text);
    let result = catch_unwind(AssertUnwindSafe(|| {
        let alarms = parse_alarms(&text);
        let cells = calendar_month(
            year as i64,
            month as u32,
            &alarms,
            (today_year as i64, today_month as u32, today_day as u32),
        );
        let mut out = String::new();
        for c in cells {
            out.push_str(&format!(
                "{}\t{}\t{}\t{}\t{}\t{}\t{}\n",
                c.year, c.month, c.day, c.flags, c.alarm_count, c.first_hour, c.first_minute
            ));
        }
        out
    }))
    .unwrap_or_default();
    return_string(&env, &result)
}

#[no_mangle]
pub extern "system" fn Java_com_nadson_alarme_RustCore_nativeCountdown(
    env: JNIEnv,
    _class: JClass,
    trigger_ms: jlong,
    now_ms: jlong,
) -> jstring {
    let result = catch_unwind(|| countdown_text(trigger_ms, now_ms))
        .unwrap_or_else(|_| String::new());
    return_string(&env, &result)
}

/// Estatísticas: linhas chave=valor + "series=d,s,m;d,s,m;..." (14 dias).
#[no_mangle]
pub extern "system" fn Java_com_nadson_alarme_RustCore_nativeStats(
    mut env: JNIEnv,
    _class: JClass,
    events_text: JString,
    now_ms: jlong,
    offset_ms: jlong,
) -> jstring {
    let text = read_string(&mut env, &events_text);
    let result = catch_unwind(AssertUnwindSafe(|| {
        let events = parse_events(&text);
        let s = statistics(&events, now_ms, offset_ms);
        let series: Vec<String> = s
            .last14
            .iter()
            .map(|(d, sn, m)| format!("{},{},{}", d, sn, m))
            .collect();
        format!(
            "dismissed={}\nsnoozed={}\nmissed={}\ntotal={}\nstreak={}\nseries={}\n",
            s.dismissed,
            s.snoozed,
            s.missed,
            s.total_rings,
            s.streak,
            series.join(";")
        )
    }))
    .unwrap_or_default();
    return_string(&env, &result)
}

/// Decisão de soneca: "can=1\ttrigger=<ms>\tremaining=<n>".
#[no_mangle]
pub extern "system" fn Java_com_nadson_alarme_RustCore_nativeSnooze(
    mut env: JNIEnv,
    _class: JClass,
    alarm_line: JString,
    snoozes_used: jint,
    now_ms: jlong,
) -> jstring {
    let text = read_string(&mut env, &alarm_line);
    let result = catch_unwind(AssertUnwindSafe(|| match Alarm::from_line(text.trim()) {
        Ok(alarm) => {
            let d = snooze_decision(&alarm, snoozes_used as i64, now_ms);
            format!(
                "can={}\ttrigger={}\tremaining={}",
                if d.can_snooze { 1 } else { 0 },
                d.trigger_ms,
                d.remaining
            )
        }
        Err(_) => "can=0\ttrigger=0\tremaining=0".to_string(),
    }))
    .unwrap_or_else(|_| "can=0\ttrigger=0\tremaining=0".to_string());
    return_string(&env, &result)
}

/// Decisão pós-disparo: "disable=1\tnext=<ms ou -1>".
#[no_mangle]
pub extern "system" fn Java_com_nadson_alarme_RustCore_nativeAfterFire(
    mut env: JNIEnv,
    _class: JClass,
    alarm_line: JString,
    fired_ms: jlong,
    offset_ms: jlong,
) -> jstring {
    let text = read_string(&mut env, &alarm_line);
    let result = catch_unwind(AssertUnwindSafe(|| match Alarm::from_line(text.trim()) {
        Ok(alarm) => {
            let d = after_fire(&alarm, fired_ms, offset_ms);
            format!(
                "disable={}\tnext={}",
                if d.disable { 1 } else { 0 },
                d.next_ms.unwrap_or(-1)
            )
        }
        Err(_) => "disable=0\tnext=-1".to_string(),
    }))
    .unwrap_or_else(|_| "disable=0\tnext=-1".to_string());
    return_string(&env, &result)
}

/// Exporta backup. prefs_text: linhas "chave\tvalor" (valor cru).
#[no_mangle]
pub extern "system" fn Java_com_nadson_alarme_RustCore_nativeBackupExport(
    mut env: JNIEnv,
    _class: JClass,
    alarms_text: JString,
    history_text: JString,
    prefs_text: JString,
    exported_ms: jlong,
) -> jstring {
    let alarms_s = read_string(&mut env, &alarms_text);
    let history_s = read_string(&mut env, &history_text);
    let prefs_s = read_string(&mut env, &prefs_text);
    let result = catch_unwind(AssertUnwindSafe(|| {
        let alarms = parse_alarms(&alarms_s);
        let history = parse_events(&history_s);
        let prefs: Vec<(String, String)> = prefs_s
            .lines()
            .filter(|l| !l.is_empty())
            .filter_map(|l| l.split_once('\t'))
            .map(|(k, v)| (k.to_string(), v.to_string()))
            .collect();
        export_backup(&alarms, &history, &prefs, exported_ms)
    }))
    .unwrap_or_default();
    return_string(&env, &result)
}

/// Importa backup com validação.
/// Sucesso: "OK\nexported_ms=N\nalarms=N\n<linhas>\nhistory=M\n<linhas>\nprefs=K\n<chave\tvalor...>"
/// Erro: "ERRO\t<mensagem>".
#[no_mangle]
pub extern "system" fn Java_com_nadson_alarme_RustCore_nativeBackupImport(
    mut env: JNIEnv,
    _class: JClass,
    content: JString,
) -> jstring {
    let text = read_string(&mut env, &content);
    let result = catch_unwind(AssertUnwindSafe(|| match import_backup(&text) {
        Ok(data) => {
            let mut out = String::new();
            out.push_str("OK\n");
            out.push_str(&format!("exported_ms={}\n", data.exported_ms));
            out.push_str(&format!("alarms={}\n", data.alarms.len()));
            for a in &data.alarms {
                out.push_str(&a.to_line());
                out.push('\n');
            }
            out.push_str(&format!("history={}\n", data.history.len()));
            for e in &data.history {
                out.push_str(&e.to_line());
                out.push('\n');
            }
            out.push_str(&format!("prefs={}\n", data.prefs.len()));
            for (k, v) in &data.prefs {
                // valor cru pode conter tab/quebra: percent-encode para o protocolo
                out.push_str(&format!("{}\t{}\n", k, encode(v)));
            }
            out
        }
        Err(e) => format!("ERRO\t{}", e),
    }))
    .unwrap_or_else(|_| "ERRO\tfalha ao ler o backup".to_string());
    return_string(&env, &result)
}
