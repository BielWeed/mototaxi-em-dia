package com.mototaxiemdia.core
import java.io.File
import java.io.PrintStream
object V {
    fun f(s: Any?) = (s ?: "-").toString().replace("\t", " ").replace("\n", " / ")
    @JvmStatic fun main(a: Array<String>) {
        val out = PrintStream(java.io.BufferedOutputStream(System.out, 1 shl 16), false, "UTF-8"); val c = Probe.ctx()
        File(a[0]).readLines().forEachIndexed { i, line ->
            var s = TalkState()
            line.split("|").forEachIndexed { k, m0 -> val m = m0.replace("\\p", "|").replace("\\n", "\n")
                val u = m.startsWith("~u"); val t = RideTalk().handle(s, if (m == "~a") TalkInput("", InputKind.AUDIO) else TalkInput(m.removePrefix("~u")), if (u) c.copy(screenDelivered = false) else c)
                val back = TalkStateCodec.fromMap(TalkStateCodec.toMap(t.state)); val d = t.state.draft
                val made = t.effects.filterIsInstance<TalkEffect.CreateRides>().firstOrNull()
                out.println(listOf(i, k, m, t.state.step, d.pickup, d.dropoff, t.state.shownPriceCents, d.kind, d.bikes, d.scheduledAt, d.changeForCents, d.roundTrip, d.parcelWhat, d.parcelReceiver, d.parcelPayer, back == t.state,
                    made?.let { it.draft.pickup }, made?.let { it.draft.dropoff }, made?.priceCents, made?.let { originalMessageNote(it.draft) }, made?.let { "" + it.draft.bikes + "," + it.draft.scheduledAt + "," + it.draft.changeForCents + "," + it.draft.kind + "," + it.draft.roundTrip }, t.effects.joinToString(",") { it.javaClass.simpleName }, t.reply, if (d.said.isBlank()) "" else originalMessageNote(d), d.released.replace("\n", "//")).joinToString("\t") { f(it) })
                s = back ?: t.state
            }
        }
        out.flush()
    }
}
