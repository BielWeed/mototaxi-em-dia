package com.mototaxiemdia.core
import java.io.File
import java.time.*
object Probe {
    val list = listOf(Place("centro","Centro",800),Place("santa-rita","Santa Rita",1000),Place("boa-vista","Boa Vista",1500),Place("rodoviaria","Rodoviária",1000),Place("hospital","Hospital",1000))
    val base = BaseSettings(name="Base",city="Monte Carmelo, MG",normalPriceCents=900,nightExtraCents=300)
    val hours=(1..7).map{DayHours(it,true,0,1440)}
    val now=ZonedDateTime.of(2026,12,31,14,0,0,0,ZoneId.of("America/Sao_Paulo")).toInstant().toEpochMilli()
    fun ctx(p:Passenger=Passenger("p","Ana"),c:String="Monte Carmelo, MG",pl:List<Place> = list,deliv:Boolean=true)=TalkContext(base.copy(city=c),hours,pl,p,emptyList(),freeDrivers=2,now=now,screenDelivered=deliv,newKey={"k"})
    fun st(s:String)=when(s){
        "P"->TalkState(TalkStep.ASK_PICKUP); "S"->TalkState()
        "E"->TalkState(TalkStep.ASK_PICKUP,RideDraft(kind=RideKind.PARCEL,parcelWhat="Documento"))
        "Q"->TalkState(TalkStep.PRICE_ASK)
        else->TalkState(TalkStep.ASK_DROPOFF,RideDraft(pickup="Centro",pickupPlaceId="centro")) }
    @JvmStatic fun main(a:Array<String>){
        val out=java.io.PrintStream(System.out,true,"UTF-8")
        for(line in File(a[0]).readLines(Charsets.UTF_8)){
            if(line.isBlank())continue
            if(line.startsWith("#")){out.println(line);continue}
            val parts=line.split("|"); val h=parts[0].split("@")
            var s=st(h[0]); var c=ctx()
            for(o in h.drop(1)) c=when{ o.startsWith("last=")->c.copy(passenger=c.passenger.copy(lastPickup=o.drop(5))); o.startsWith("city=")->c.copy(settings=c.settings.copy(city=o.drop(5))); o.startsWith("add=")->c.copy(places=c.places+o.drop(4).split(";").map{Place("x"+it,it,2500)}); else->c}
            val tr=StringBuilder(); val compact=a.size>1; val cp=StringBuilder()
            for(m0 in parts.drop(1)){
                val und=m0.startsWith("~"); val m=m0.removePrefix("~")
                val t=RideTalk().handle(s,TalkInput(m),if(und)c.copy(screenDelivered=false) else c)
                val cr=t.effects.filterIsInstance<TalkEffect.CreateRides>().firstOrNull()
                tr.append("\n   > $m  => ${t.state.step} [${t.state.draft.pickup}] -> [${t.state.draft.dropoff}] R$=${t.state.shownPriceCents}")
                if(t.state.step in setOf(TalkStep.ASK_PICKUP_AREA,TalkStep.ASK_DROPOFF_AREA,TalkStep.PRICE_SHOWN,TalkStep.PRICE_ASK)) tr.append("  \""+t.reply?.replace("\n"," / ")?.take(150)+"\"")
                if(cr!=null) tr.append("  GRAVOU ${cr.priceCents} | "+t.reply?.replace("\n"," / ")?.take(90))
                if(compact){ val q=if(t.state.step in setOf(TalkStep.ASK_PICKUP_AREA,TalkStep.ASK_DROPOFF_AREA)) t.reply!!.replace("\n"," ").let{r-> if("fica aqui em" in r) "?AQUI" else if("bairro daqui?" in r) "?CIDADE("+r.substringAfter("*").substringBefore(" é bairro")+")" else if("O bairro é" in r) "?CONF("+r.substringAfter("O bairro é ").substringBefore("?")+")" else "?BAIRRO"} else if(t.state.step==TalkStep.REVIEW) "RESUMO "+(t.state.shownPriceCents?:"ATENDENTE") else if(cr!=null) "GRAVOU "+cr.priceCents else t.state.step.toString()+(if(t.state.step in setOf(TalkStep.PRICE_SHOWN,TalkStep.PRICE_ASK)) " "+t.reply!!.replace("\n"," ").take(75) else ""); cp.append(" | $m => $q")
                  if(m0==parts.last()) cp.append("   [${t.state.draft.pickup}]->[${t.state.draft.dropoff}]") }
                s=t.state
            }
            out.println(if(compact) h.joinToString("@")+cp else h.joinToString("@")+tr)
        }
    }
}
