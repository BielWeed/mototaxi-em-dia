# Telas do mototaxi para o FigCraft: python -X utf8 telas.py saida.json
import json,sys
from base_tela import *
T=[];H=780;NV="#17181A"
ABAS=["Base","Corridas","Passageiros","Ajustes"]
def tela(n):
    q=Tela(n,len(T)*400,1.0,H); T.append(q); return q
def abas(q,i):
    q.ret(0,H-64,360,64,"#FFFFFF",BD)
    for k,a in enumerate(ABAS):
        if k==i: q.ret(k*90+8,H-54,74,40,VC,None,12)
        q.txt(k*90,H-43,a,12,700 if k==i else 400,TX if k==i else CZ,90,"CENTER")
def bot(q,x,y,w,t,c=VD,h=48,tam=16,b=None,tx=TX): q.ret(x,y,w,h,c,b,14); q.txt(x,y+(h-round(tam*1.38))/2,t,tam,700,tx,w,"CENTER")
def rota(q,x,y,de,para,w=250):
    q.ret(x,y+6,10,10,None,TX,5,2.5); q.linha(x+5,y+18,x+5,y+30,CT,2); q.ret(x,y+32,10,10,TX,None,2)
    q.txt(x+20,y,de,15,500,TX,w); q.txt(x+20,y+26,para,15,500,TX,w)
def verde(q,t): q.ret(24,q.y,312,40,"#E1F1E7",None,12); q.ret(38,q.y+15,10,10,"#2E8B57",None,5); q.txt(56,q.y+10,t,14,500,"#1E6B47"); q.y+=50
def voltou(q,itens):
    for i,(n,s) in enumerate(itens):
        x=24+(i%2)*160; y=q.y+(i//2)*98
        q.ret(x,y,152,90,"#FFFFFF",BD,16); q.txt(x+12,y+8,n,16,700,TX,130); q.txt(x+12,y+29,s,12,400,CZ,136); bot(q,x+8,y+48,136,"Voltou",NV,36,15,None,"#FFFFFF")
    q.y+=((len(itens)+1)//2)*98
def fila(q,ns):
    y=q.y; q.ret(24,y,312,len(ns)*40+2,"#FFFFFF",BD,16)
    for i,n in enumerate(ns):
        yy=y+i*40
        if i: q.ret(24,yy,312,1,BD)
        q.ret(36,yy+8,24,24,VD if i==0 else "#EFECE4",None,12); q.txt(36,yy+11,str(i+1),13,700,TX,24,"CENTER"); q.txt(72,yy+9,n,15,700 if i==0 else 500)
        if i==0: q.txt(180,yy+11,"é a vez",13,700,TX,132,"RIGHT")
        q.seta(318,yy+20)
    q.y+=len(ns)*40+10
def cab(q,t,b):
    q.topo(t,False); bot(q,206,40,130,b,"#FFFFFF",40,14,CT)
# 1
def cartao(a,y):
    a.ret(24,y,312,214,"#FFFFFF",VD,16,2.5); a.txt(40,y+12,"Ana",17,700); a.txt(150,y+14,"pediu há 3 min",13,400,CZ,154,"RIGHT"); a.seta(318,y+24)
    rota(a,41,y+42,"Rua Goiás, 120, Centro","Rodoviária",180); a.txt(240,y+54,"R$ 10",17,700,TX,80,"RIGHT"); a.ret(40,y+98,280,1,BD)
    a.txt(40,y+106,"É a vez de João",14,700,TX,130); a.txt(170,y+106,"Mandar outro",14,500,TX,150,"RIGHT"); a.ret(236,y+126,84,1.2,TX)
    bot(a,36,y+140,154,"WhatsApp de João",tam=15,h=54); bot(a,198,y+140,126,"Já falei com ele","#FFFFFF",54,14,CT); return y+222
def espera(a,y,t,p,q):
    a.ret(24,y,312,60,"#FFFFFF",BD,14); a.txt(40,y+9,t,15,700,TX,200); a.txt(40,y+31,p,13,400,CZ,210); a.txt(230,y+20,q,13,400,CZ,74,"RIGHT"); a.seta(318,y+30); return y+68
def topoBase(a):
    cab(a,"Base","+ Nova corrida"); a.y-=2; verde(a,"Robô respondendo no WhatsApp"); a.seta(318,a.y-30)
def livres(a,ns): a.rot("LIVRES, NA ORDEM"); a.txt(196,a.y-27,"+ Chegou alguém",14,700,TX,140,"RIGHT"); fila(a,ns)
H=800
a=tela("1 Base"); topoBase(a); a.rot("PRECISANDO DE MOTO: 2"); a.y=espera(a,cartao(a,a.y),"Encomenda de Paulo","Av. Brasil para Santa Rita","há 1 min")
a.rot("NA RUA: 2"); voltou(a,[("Pedro","saiu 14:02, Santa Rita"),("Bia","saiu 14:10, Hospital")]); livres(a,["João","Carlos"]); print("base",a.y,H-64); abas(a,0)
# 2
b=tela("2 Depois"); topoBase(b); y=b.y+4
b.ret(24,y,312,104,VC,None,16); b.txt(40,y+12,"Falta avisar Ana que João foi",15,700,TX,280); bot(b,36,y+42,180,"WhatsApp de Ana",h=50,tam=15); bot(b,224,y+42,100,"Não precisa","#FFFFFF",50,13,CT); b.y=y+112
b.rot("PRECISANDO DE MOTO: 1"); b.y=espera(b,b.y,"Encomenda de Paulo","Av. Brasil para Santa Rita","há 2 min")
b.rot("NA RUA: 2"); voltou(b,[("Bia","saiu 14:10, Hospital"),("João","saiu 14:12, Rodoviária")]); livres(b,["Carlos","Pedro"]); print("depois",b.y,H-64-60)
b.ret(16,H-126,328,52,NV,None,14); b.txt(32,H-110,"Pedro voltou: fim da fila",14,500,"#FFFFFF",200); b.txt(236,H-111,"Desfazer",15,700,VD,92,"RIGHT"); abas(b,0)
# 3
c=tela("3 Outro"); c.topo("Quem vai buscar a Ana?"); c.ret(24,c.y,312,66,VC,None,14); c.txt(40,c.y+12,"O João continua sendo o primeiro da fila. Fica anotado que foi fora da vez.",14,400,TX,262); c.y+=74
c.rot("LIVRES"); c.grupo([("Carlos","2º da fila")]); c.rot("NA RUA, VÃO QUANDO TERMINAR"); c.grupo([("Pedro","saiu 14:02, Santa Rita"),("Bia","saiu 14:10, Hospital")])
# 4
m=tela("4 Um motoqueiro"); m.topo("Carlos"); m.ret(24,m.y,312,40,VC,None,12); m.txt(40,m.y+10,"2º da fila, desde 13:50",14,700); m.y+=52
m.grupo([("Passar a vez","Vai para o fim da fila"),("Saiu do ponto","Almoço, oficina, foi embora. Volta quando você tocar em Chegou"),("Mudar o lugar na fila","Você escolhe a posição")]); m.rot("HOJE"); m.grupo([("3 corridas, R$ 33",None),("Diária: falta receber R$ 20",None)]); m.grupo([("Ligar para o Carlos","(34) 90000-0002"),("Mudar nome ou telefone",None)])
# 5
d=tela("5 Quem chegou"); d.topo("Quem chegou?"); d.txt(24,d.y,"Entra no fim da fila.",14,400,CZ); d.y+=32; y=d.y
for n,t in (("Marcos","não veio hoje"),("Rafael","não veio hoje"),("Tiago","saiu 12:05")): d.ret(24,y,312,62,"#FFFFFF",BD,16); d.txt(40,y+10,n,16,700,TX,140); d.txt(40,y+33,t,13,400,CZ,140); bot(d,212,y+8,116,"Chegou",VD,46,15); y+=70
d.botao("+ Novo motoqueiro")
# 6
c=tela("6 Corrida"); c.topo("Corrida de Ana"); y=c.y+2
c.ret(24,y,312,40,VC,None,12); c.txt(40,y+10,"João foi chamado às 14:12",15,700); y+=50
c.ret(24,y,312,142,"#FFFFFF",BD,16); c.txt(40,y+12,"Ana",17,700); c.txt(200,y+12,"R$ 10",17,700,TX,120,"RIGHT"); rota(c,41,y+44,"Rua Goiás, 120, Centro","Rodoviária"); c.txt(40,y+110,"Corrida 14, pedida às 14:09",13,400,CZ); y+=154
bot(c,24,y,152,"WhatsApp de Ana",'#FFFFFF',52,15,CT); bot(c,184,y,152,"Ligar para Ana","#FFFFFF",52,15,CT); y+=62
bot(c,24,y,312,"João voltou",NV,54,16,None,"#FFFFFF"); y+=66; c.y=y
c.grupo([("Avisar a Ana de novo",None),("Trocar o motoqueiro",None),("Mudar endereço ou valor",None),("Cancelar a corrida","O João volta para o 1º lugar","perigo")])
# 7
g=tela("7 Nova corrida"); g.topo("Nova corrida"); g.txt(24,g.y,"Para quem ligou ou veio até o ponto.",14,400,CZ); g.y+=30
g.campo("Onde buscar","Rua Goiás, 120, Centro"); g.campo("Para onde vai","Rodoviária"); g.campo("Valor","R$ 10","Já veio dos seus preços. Pode mudar."); g.campo("Nome (se quiser)","Lúcia"); g.campo("Telefone (se quiser)","(34) 90000-0014")
g.grupo([("É encomenda",None,"des"),("É para outra hora",None,"des")]); print("nova",g.y,H-76); g.botao("Pronto, escolher a moto")
# 8
e=tela("8 Corridas"); e.topo("Corridas",False); e.ret(24,e.y,312,72,NV,None,16)
for x,n,r in((40,"23","corridas hoje"),(180,"R$ 40","de diárias recebidas")): e.txt(x,e.y+10,n,22,700,"#FFFFFF",140); e.txt(x,e.y+43,r,12,400,"#CFCBC0",150)
e.y+=80; e.rot("COM HORA MARCADA"); y=e.y; e.ret(24,y,312,80,"#FFFFFF",BD,16); e.txt(40,y+28,"17:30",18,700,TX,60); e.txt(108,y+9,"Dona Lúcia",16,700); e.txt(108,y+32,"Rua Bahia para o Hospital",13,400,CZ,200); e.txt(108,y+52,"O celular toca às 17:15",13,400,CZ,200); e.seta(318,y+40); e.y+=88
e.rot("HOJE, POR MOTOQUEIRO"); y=e.y
for n,s_,p in (("João","8 corridas, R$ 84",1),("Pedro","7 corridas, R$ 79",1),("Bia","5 corridas, R$ 52",0),("Carlos","3 corridas, R$ 33",0)):
    e.ret(24,y,312,62,"#FFFFFF",BD,16); e.txt(40,y+10,n,16,700,TX,120); e.txt(40,y+33,s_,13,400,CZ,150)
    if p: e.txt(196,y+22,"Diária paga",14,700,"#1E6B47",124,"RIGHT")
    else: bot(e,192,y+9,136,"Receber diária","#FFFFFF",44,14,CT)
    y+=68
e.y=y+2; e.grupo([("Ver todas as corridas",None)]); print("corridas",e.y,H-64); abas(e,1)
# 9
f=tela("9 Precos"); f.topo("Bairros e preços"); f.txt(24,f.y,"De um bairro para outro, vale o preço do mais caro dos dois.",14,400,CZ); f.y+=48
f.grupo([("Centro","R$ 8"),("Santa Rita","R$ 10"),("Rodoviária","R$ 10"),("Hospital","R$ 10"),("Boa Vista","R$ 12")]); f.y+=6
f.grupo([("Preço da noite","Mais R$ 3, das 22h às 6h"),("Lugar que não está aqui","A atendente combina o valor","")]); f.botao("+ Novo bairro ou lugar")
# 10
h=tela("10 Ajustes"); h.topo("Ajustes",False)
h.grupo([("Robô responde no WhatsApp","Ligado","lig")]); h.grupo([("Motoqueiros","7 cadastrados"),("Bairros e preços","5 lugares"),("Horário da base","Todo dia, das 6h às 23h"),("Encomendas","O robô aceita","lig"),("Pagamento da corrida","Dinheiro e Pix"),("Diária que o motoqueiro paga","R$ 20")])
h.grupo([("O robô parou?","Veja o que falta para ele voltar"),("Mais ajustes","Nome da base, guardar os dados, ajuda")]); print("ajustes",h.y,H-64); abas(h,3)
# 11
p=tela("11 Passageiros"); cab(p,"Passageiros","+ Nova corrida")
p.ret(24,p.y,312,50,"#FFFFFF",CT,12); p.txt(40,p.y+14,"Procurar nome ou telefone",16,400,CZ); p.y+=58
p.rot("ESPERANDO VOCÊ RESPONDER: 1"); y=p.y; p.ret(24,y,312,122,"#FFFFFF",VD,16,2.5); p.txt(40,y+12,"Marta",17,700); p.txt(200,y+14,"há 2 min",13,400,CZ,120,"RIGHT")
p.txt(40,y+36,"Quer falar com você. O robô está esperando.",13,400,CZ,280); bot(p,36,y+62,180,"WhatsApp de Marta",h=48,tam=15); bot(p,224,y+62,100,"Já respondi","#FFFFFF",48,13,CT); p.y=y+130
p.rot("TODOS, DO MAIS RECENTE"); p.grupo([("Ana","12 corridas, última hoje"),("Paulo","4 corridas, última hoje. Robô desligado"),("Dona Lúcia","31 corridas, última ontem"),("Rita","2 corridas, última em 21/12"),("Seu Antônio","9 corridas, última em 18/12")]); print("passageiros",p.y,H-64); abas(p,2)
# 12
r=tela("12 Um passageiro"); r.topo("Ana"); y=r.y
bot(r,24,y,312,"Nova corrida para Ana",h=54); y+=64; bot(r,24,y,152,"WhatsApp de Ana","#FFFFFF",50,15,CT); bot(r,184,y,152,"Ligar para Ana","#FFFFFF",50,15,CT); r.y=y+58
r.rot("CORRIDAS: 12"); r.grupo([("Rodoviária, R$ 10","Hoje às 14:09, com João"),("Hospital, R$ 10","26/12 às 08:20, com Bia"),("Ver todas",None)])
r.rot("SOBRE ANA"); r.grupo([("Onde costuma ser buscada","Rua Goiás, 120, Centro"),("Robô responde Ana","Desligue para só você responder","lig"),("Mudar nome ou telefone","(34) 90000-0011"),("Apagar os dados de Ana","Some nome, telefone e endereço. Não tem volta","perigo")]); print("um",r.y,H)
# 13
z=tela("13 Base chamando"); topoBase(z); z.rot("PRECISANDO DE MOTO: 2"); y=z.y
z.ret(24,y,312,196,"#FFFFFF",VD,16,2.5); z.txt(40,y+12,"Ana",17,700); z.txt(150,y+14,"pediu há 3 min",13,400,CZ,154,"RIGHT"); z.seta(318,y+24)
rota(z,41,y+42,"Rua Goiás, 120, Centro","Rodoviária",180); z.txt(240,y+54,"R$ 10",17,700,TX,80,"RIGHT"); z.ret(40,y+98,280,1,BD)
z.txt(40,y+106,"Você mandou a mensagem para João?",14,700,TX,280); bot(z,36,y+132,170,"João foi chamado",tam=15,h=52); bot(z,214,y+132,110,"Ainda não","#FFFFFF",52,14,CT); z.y=y+204
z.y=espera(z,z.y,"Encomenda de Paulo","Av. Brasil para Santa Rita","há 1 min")
z.rot("NA RUA: 2"); voltou(z,[("Pedro","saiu 14:02, Santa Rita"),("Bia","saiu 14:10, Hospital")]); livres(z,["João","Carlos"]); print("chamando",z.y,H-64); abas(z,0)
json.dump(dict(name="Mototaxi em Dia",schemaVersion=0,document=dict(id="0:0",name="Document",type="DOCUMENT",children=[dict(id="0:1",name="Telas",type="CANVAS",backgroundColor=cor("#D9D5CA"),children=[q.no() for q in T])]),components={},styles={}),open(sys.argv[1],"w",encoding="utf-8"),ensure_ascii=False)
