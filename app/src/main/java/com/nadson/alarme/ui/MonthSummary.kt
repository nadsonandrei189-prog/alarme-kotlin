package com.nadson.alarme.ui

/**
 * Contagem de plantões do mês para o resumo das Estatísticas.
 *
 * Plantão do mês é dia marcado OU ocorrido: quem monta [markedDays]
 * inclui os dias com evento no histórico (alarme já tocado) e os dias
 * com alarme único marcado. Isso importa porque o alarme único é
 * desligado depois de tocar — contar só alarme ligado fazia os
 * plantões passados do mês sumirem do resumo ("0 plantões" num mês
 * com 7 plantões, defeito visto no aparelho em 2026-12-31).
 *
 * [weeklyMasks] são as máscaras dos alarmes semanais ligados
 * (bit 0 = domingo ... bit 6 = sábado) e [firstWeekday] é o dia da
 * semana do dia 1 do mês, na mesma convenção.
 */
fun countMonthShiftDays(
    daysInMonth: Int,
    markedDays: Set<Int>,
    weeklyMasks: List<Int>,
    firstWeekday: Int
): Int {
    val days = markedDays.filterTo(mutableSetOf()) { it in 1..daysInMonth }
    for (day in 1..daysInMonth) {
        val weekday = (firstWeekday + day - 1) % 7
        if (weeklyMasks.any { mask -> mask and (1 shl weekday) != 0 }) {
            days.add(day)
        }
    }
    return days.size
}
