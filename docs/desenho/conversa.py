# Conversa do robo. Fonte unica: gera conversa.txt (para revisar) e e lida por pagina.py
MENU="1. 🏍️ Pedir uma moto\n2. 📦 Mandar uma encomenda\n3. 💰 Saber o preço\n4. 💬 Falar com a atendente\n✍️ Responda o número ou escreva do seu jeito."
C=[
("Pedir uma moto","Passageiro novo. São 4 perguntas até a corrida.",[
("c","Boa noite"),("r","🌙 *Boa noite! Aqui é a Mototáxi Central.*\nDo que você precisa?\n"+MENU),
("c","1"),("r","👤 *Qual é o seu nome?*"),
("c","Ana"),("r","📍 *Ana, onde a moto te busca?*\nEscreva a rua, o número e o bairro."),
("c","rua goias 120 centro"),("r","🏁 *Para onde você vai?*\nEscreva o endereço ou o nome do lugar."),
("c","rodoviaria"),("r","📋 *Confira a corrida:*\n📍 Buscar em: Rua Goiás, 120, Centro\n🏁 Ir para: Rodoviária\n💰 Valor: R$ 10,00\n💵 Você paga ao motoqueiro, em dinheiro ou Pix.\n1. ✅ Confirmar\n2. ✏️ Mudar alguma coisa\n3. 📅 Marcar para outra hora\n4. ❌ Desistir"),
("c","sim"),("r","📝 *Corrida 14 anotada!*\n🏍️ A atendente vai chamar o próximo motoqueiro livre.\n❌ Para desistir, escreva *cancelar*.")]),
("Do jeito solto, e quem já é da casa","O robô entende tudo numa frase só, lembra do endereço e responde “cadê a moto?”.",[
("c","manda uma moto aqui em casa pra ir no hospital"),("r","📋 *Ana, confira a corrida:*\n📍 Buscar em: Rua Goiás, 120, Centro (o da última vez)\n🏁 Ir para: Hospital\n💰 Valor: R$ 10,00\n💵 Você paga ao motoqueiro, em dinheiro ou Pix.\n1. ✅ Confirmar\n2. ✏️ Mudar alguma coisa\n3. 📅 Marcar para outra hora\n4. ❌ Desistir"),
("c","isso"),("r","📝 *Corrida 27 anotada!*\n⏳ Agora não tem motoqueiro livre no ponto. A atendente chama assim que um voltar.\n❌ Para desistir, escreva *cancelar*."),
("c","cade a moto?"),("r","⏳ *Sua corrida 27 está na lista.*\nNenhum motoqueiro foi chamado ainda.\n1. 💬 Falar com a atendente\n2. ❌ Desistir da corrida"),
("c","e agora?"),("r","🏍️ *A base chamou o João às 14:12 para te buscar.*\n1. 💬 Falar com a atendente\n2. ❌ Desistir da corrida")]),
("Mandar uma encomenda","",[
("c","2"),("r","📦 *O que é a encomenda?*\nPrecisa caber na moto. Não levamos gás, combustível nem nada inflamável."),
("c","um documento"),("r","📍 *Onde o motoqueiro pega?*\nEscreva a rua, o número e o bairro."),
("c","av brasil 300 centro"),("r","🏁 *Onde ele entrega?*\nEscreva a rua, o número e o bairro."),
("c","rua bahia 45 santa rita"),("r","👤 *Quem vai receber lá?*\nEscreva o nome e, se tiver, o telefone."),
("c","Paulo"),("r","💵 *Quem paga o motoqueiro?*\n1. 🙋 Quem manda\n2. 🏠 Quem recebe"),
("c","1"),("r","📋 *Confira a entrega:*\n📦 Documento\n📍 Pegar em: Avenida Brasil, 300, Centro\n🏁 Entregar em: Rua Bahia, 45, Santa Rita\n👤 Quem recebe: Paulo\n💰 Valor: R$ 10,00, pago por quem manda\n1. ✅ Confirmar\n2. ✏️ Mudar alguma coisa\n3. 📅 Marcar para outra hora\n4. ❌ Desistir")]),
("Marcar para outra hora e desistir","",[
("c","quero uma moto amanha 7 da manha"),("r","📅 *Amanhã, quinta, às 07:00.*\n📍 Onde a moto te busca?\nEscreva a rua, o número e o bairro, ou responda 1.\n1. 📍 Rua Goiás, 120, Centro"),
("c","1"),("r","🏁 *Para onde você vai?*\nEscreva o endereço ou o nome do lugar."),
("c","rua das flores 80 boa vista"),("r","📋 *Confira a corrida:*\n📅 Amanhã, quinta, às 07:00\n📍 Buscar em: Rua Goiás, 120, Centro\n🏁 Ir para: Rua das Flores, 80, Boa Vista\n💰 Valor: R$ 12,00\n💵 Você paga ao motoqueiro, em dinheiro ou Pix.\n1. ✅ Confirmar\n2. ✏️ Mudar alguma coisa\n3. ❌ Desistir"),
("c","1"),("r","📝 *Corrida 31 marcada: amanhã, quinta, às 07:00.*\n🔔 A atendente recebe um aviso antes dessa hora.\n❌ Para desistir, escreva *cancelar*."),
("c","cancelar"),("r","⚠️ *Cancelar a corrida de amanhã, às 07:00?*\n1. ❌ Sim, cancelar\n2. ↩️ Não, deixar marcada"),
("c","1"),("r","✅ *Corrida cancelada.*\nQuando precisar, é só chamar.")]),
("Preço, lugar que não está na lista e atendente","Na dúvida, o robô pergunta ou passa para a atendente. Nunca inventa preço.",[
("c","quanto fica do centro no santa rita"),("r","💰 *Do Centro para Santa Rita: R$ 10,00.*\n🌙 Das 22h às 6h: R$ 13,00.\n1. 🏍️ Pedir essa corrida\n2. 💬 Falar com a atendente"),
("c","1"),("r","📍 *Onde a moto te busca, no Centro?*\nEscreva a rua e o número."),
("c","rua goias 120, e na verdade vou pra fazenda do seu ze"),("r","📋 *Confira a corrida:*\n📍 Buscar em: Rua Goiás, 120, Centro\n🏁 Ir para: Fazenda do seu Zé\n💰 Valor: a atendente vai combinar com você\n1. 📩 Mandar para a atendente\n2. ✏️ Mudar alguma coisa\n3. ❌ Desistir"),
("c","1"),("r","💬 *Pronto, passei o seu pedido para a atendente.*\nEla combina o valor com você por aqui. A moto só sai depois disso."),
]),
 ("Coisas que aparecem no meio","",[
("c","preciso de 2 motos, eu e minha filha"),("r","🏍️🏍️ *São 2 motos, uma pessoa em cada.*\n📍 Onde elas buscam vocês?\nEscreva a rua, o número e o bairro."),
("c","to na frente da padaria do ze"),("r","📍 *Em frente à padaria do Zé.*\nQual é o bairro?"),
("c","centro. tem troco pra 50?"),("r","💵 *Anotei: troco para R$ 50.*\n🏁 Para onde vocês vão?\nEscreva o endereço ou o nome do lugar."),
("c","banco, espera 5 min e volta"),("r","⏳ *Com espera e volta, a atendente combina o valor.*\n1. 📩 Mandar para a atendente\n2. 🏍️ Só a ida ao banco\n3. ❌ Desistir")]),
("Quando o motoqueiro já foi chamado","A corrida fica em destaque na tela da secretária.",[
("c","cancela, peguei carona"),("r","⚠️ *O João já foi chamado.*\nPassei o seu cancelamento para a atendente avisar ele."),
("c","ok"),("r","👍 *Certo.* A atendente continua com você por aqui.")]),
("Fora do horário e mensagem que ele não entende","",[
("c","🎤 (áudio)"),("r","🔇 *Ainda não consigo ouvir áudio.*\nEscreva para mim ou responda o número:\n"+MENU.rsplit("\n",1)[0]),
("c","kkkk"),("r","🤔 *Não entendi. Do que você precisa?*\n"+MENU.rsplit("\n",1)[0]),
("c","oi (às 2 da manhã, base fechada)"),("r","🌙 *Boa noite! A Mototáxi Central está fechada agora.*\n🕕 Abrimos às 06:00.\n1. 📅 Marcar uma corrida para depois das 06:00\n2. 💰 Saber o preço")]),
]
AVISOS=[("Para o motoqueiro","A secretária toca em “WhatsApp de João”. O WhatsApp abre com isto escrito e ela toca em enviar.","🏍️ *João, corrida 14*\n📍 Buscar em: Rua Goiás, 120, Centro\n🏁 Levar para: Rodoviária\n👤 Quem vai: Ana\n📱 (34) 90000-0014\n💰 Receber: R$ 10,00 (dinheiro ou Pix)\n🗺️ Mapa: maps.google.com/..."),
("Para a passageira","Ela toca em “WhatsApp de Ana” e em enviar.","🏍️ *Ana, o João está indo te buscar!*\n📍 Rua Goiás, 120, Centro\n💰 R$ 10,00, em dinheiro ou Pix")]
if __name__=="__main__":
    o=""
    for t,s,f in C:
        o+=f"\n## {t}\n{s}\n"+"".join(("PASSAGEIRO: " if q=="c" else "ROBO: ")+x+"\n\n" for q,x in f)
    for t,s,x in AVISOS: o+=f"\n## Mensagem pronta: {t}\n{s}\n{x}\n"
    open("conversa.txt","w",encoding="utf-8").write(o)
