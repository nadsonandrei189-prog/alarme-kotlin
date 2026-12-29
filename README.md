# Alarme

Despertador de plantões do Nadson: calendário para marcar os dias,
alarme em tela cheia com o celular bloqueado, soneca, tarefas para
acordar, estatísticas e backup. Núcleo em Rust, casca Kotlin
framework-only, sem anúncios e sem conta — tudo guardado no aparelho.

Versão atual: **1.1** (versionCode 2), pacote `com.nadson.alarme`.
Atualiza por cima da 1.0 preservando alarmes, histórico e ajustes
(mesma assinatura, mesmo formato de dados). Sons embutidos: ver
[SONS.md](SONS.md).

Build manual (sem Gradle): `./build.sh` — cargo test, cargo
aarch64, aapt2, kotlinc, d8, zipalign, apksigner.
