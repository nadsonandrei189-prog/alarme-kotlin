//! Núcleo Rust do Alarme.
//!
//! O Rust é dono das decisões: modelo de alarme, próximo disparo, grade do
//! calendário, contagem regressiva, regras de soneca/pós-disparo,
//! estatísticas e o formato de backup. A casca Kotlin (framework-only) só
//! executa o que o Android exige em Java/Kotlin: telas, AlarmManager,
//! serviço em primeiro plano, notificações, som e SQLite.

pub mod backup;
pub mod engine;
pub mod jni_bridge;
pub mod model;
pub mod time;
