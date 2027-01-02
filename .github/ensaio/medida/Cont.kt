package com.mototaxiemdia.core
import java.io.File
import java.io.PrintStream
/** Lote cego ate o fim: depois das mensagens do lote a pessoa responde ao que o robo pergunta. modo 0: dia e hora completos; 1: so a hora. */
object Cont {
    @JvmStatic fun main(a: Array<String>) {
        val out = PrintStream(java.io.BufferedOutputStream(System.out, 1 shl 16), false, "UTF-8"); val full0 = Probe.ctx(); val mode = a[1].toInt()
        File(a[0]).readLines().filter { it.isNotBlank() }.forEachIndexed { i, line ->
            val p = line.split(" # "); val want = p[1].substringBefore(";"); val q = ArrayDeque(p[2].split("|")); var s = TalkState(); var c = if (p[0] == "DIA_NO_NOME") full0.copy(passenger = Passenger("p", "")) else full0; var k = 0; var last = ""; var whens = 0
            val full = want.substringAfter(":", ""); val hour = Regex("(?:as |daqui ).*|meio dia|meia noite|(?:cinco|seis|sete) .*|\\d+ d[ae] .*").find(full)?.value ?: full
            while (k < 25) {
                val area = s.step == TalkStep.ASK_PICKUP_AREA || s.step == TalkStep.ASK_DROPOFF_AREA
                val m = when {
                    area -> c.places.firstOrNull { normalizeWords(it.name) in normalizeWords(last) }?.name ?: "Santa Rita"
                    s.step == TalkStep.CONFIRM_AREA -> "sim"
                    s.step == TalkStep.ASK_NAME && k > 1 -> "Ana"
                    q.isNotEmpty() -> q.removeFirst()
                    s.step == TalkStep.ASK_PICKUP -> "rua e 7, centro"
                    s.step == TalkStep.ASK_DROPOFF -> "hospital"
                    s.step == TalkStep.ASK_WHEN -> { whens++; if (want == "AGORA") "agora" else if (want == "DUVIDA") (if (mode == 0) "as 18h" else "8 da noite") else if (mode == 0) full else hour }
                    s.step == TalkStep.PRICE_ASK -> "do centro pro hospital"
                    else -> "1"
                }
                last = m
                val t = RideTalk().handle(s, TalkInput(m), c); val d = t.state.draft; val made = t.effects.filterIsInstance<TalkEffect.CreateRides>().firstOrNull()
                out.println(listOf(i, k, m, t.state.step, d.pickup, d.dropoff, t.state.shownPriceCents, d.kind, d.bikes, d.scheduledAt, d.changeForCents, d.roundTrip, d.parcelWhat, d.parcelReceiver, d.parcelPayer, true,
                    made?.let { it.draft.pickup }, made?.let { it.draft.dropoff }, made?.priceCents, made?.let { originalMessageNote(it.draft) }, made?.let { "" + it.draft.bikes + "," + it.draft.scheduledAt + "," + it.draft.changeForCents + "," + it.draft.kind + "," + it.draft.roundTrip }, t.effects.joinToString(",") { it.javaClass.simpleName }, t.reply, "", d.released.replace("\n", "//")).joinToString("\t") { V.f(it) })
                t.effects.filterIsInstance<TalkEffect.SaveName>().forEach { n -> c = c.copy(passenger = c.passenger.copy(name = n.name)) }; s = t.state; k++
                if (made != null || s.step == TalkStep.HANDOFF || whens > 3) break
            }
        }
        out.flush()
    }
}
