# Pagina de aprovacao: python -X utf8 pagina.py saida.html
import sys,html,re,base64,io
from PIL import Image
from conversa import C,AVISOS
TEL=[("01","Base: a tela da secretária","Quem pede moto, quem está na rua e a fila. Voltou, um toque."),
("02","Logo depois","O João foi e o Pedro voltou. Dá para desfazer, e o aplicativo lembra de avisar a Ana."),
("03","Mandar outro","O João não perde a vez, e fica anotado que foi fora da ordem."),
("04","Tocar num motoqueiro","Passar a vez, sair para almoçar, ver o que fez hoje."),
("05","Quem chegou?","Um toque e ele entra no fim da fila."),
("06","Tocar numa corrida","Conversar, ligar, trocar motoqueiro ou cancelar."),
("07","Nova corrida","Para quem liga ou vem até o ponto."),
("08","Corridas","As de hora marcada, quanto cada um fez e quem pagou a diária."),
("09","Bairros e preços","O robô usa esta lista para dizer o preço."),
("10","Ajustes","")]
def img(n):
    im=Image.open(f"t{n}.png").convert("RGB"); b=io.BytesIO(); im.quantize(128,dither=0).save(b,"PNG",optimize=True); return base64.b64encode(b.getvalue()).decode()
def fmt(t): return re.sub(r"\*(.+?)\*",r"<b>\1</b>",html.escape(t)).replace("\n","<br>")
o='''<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Mototáxi em Dia: telas e conversa</title><style>
:root{color-scheme:light}body{margin:0;background:#f8f6f0;color:#17181a;font:17px/1.5 Roboto,"Segoe UI",system-ui,sans-serif}main{max-width:1120px;margin:auto;padding:32px 16px 64px}
h1{font-size:34px;line-height:1.15;margin:0 0 8px}h2{font-size:26px;margin:48px 0 8px;line-height:1.2}h3{font-size:18px;margin:0 0 4px;line-height:1.3}p{max-width:62ch;margin:0 0 12px}.s{color:#5f6166;font-size:15px}
ol.p{max-width:62ch;padding-left:22px}ol.p li{margin:6px 0}
.t{display:grid;grid-template-columns:repeat(auto-fill,minmax(250px,1fr));gap:32px 24px;margin-top:20px}figure{margin:0}img{width:100%;height:auto;display:block;border-radius:20px;border:1px solid #d9d5ca}figcaption{margin-top:10px}
.g{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(100%,320px),1fr));gap:32px 24px;margin-top:20px;align-items:start}
.w{background:#e9e2d6;border-radius:18px;padding:12px;display:flex;flex-direction:column;gap:7px;margin-top:10px}.m{max-width:86%;padding:8px 12px;border-radius:12px;font-size:15px;line-height:1.45;overflow-wrap:anywhere}.c{align-self:flex-end;background:#d9fdd3}.r{align-self:flex-start;background:#fff}
</style></head><body><main><h1>Mototáxi em Dia</h1><p>O robô atende o passageiro no WhatsApp e anota a corrida. A secretária manda na fila.</p>
<ol class="p"><li>O passageiro escreve. O robô pergunta onde buscar e para onde vai, diz o preço e confirma.</li><li>O celular da base toca, e a corrida aparece com o motoqueiro da vez.</li><li>A secretária chama o motoqueiro: pelo WhatsApp, com o endereço já escrito, ou falando com ele no ponto.</li><li>Quando ele volta, ela toca em <b>Voltou</b> e ele entra no fim da fila.</li></ol>
<p class="s">Ainda é desenho. Nomes, telefones e preços são inventados.</p><h2>As telas</h2><div class="t">'''
for n,t,s in TEL: o+=f'<figure><img alt="{t}" src="data:image/png;base64,{img(n)}"><figcaption><h3>{t}</h3><div class="s">{s}</div></figcaption></figure>'
o+='</div><h2>A conversa</h2><p>À direita, em verde, o passageiro. À esquerda, em branco, o robô.</p><div class="g">'
for t,s,f in C: o+=f'<section><h3>{t}</h3><div class="s">{s}</div><div class="w">'+"".join(f'<div class="m {q}">{fmt(x)}</div>' for q,x in f)+'</div></section>'
o+='</div><h2>Mensagens que a secretária manda</h2><p>O robô só consegue responder quem acabou de escrever, então estas duas saem pelo toque dela. Já vêm escritas.</p><div class="g">'
for t,s,x in AVISOS: o+=f'<section><h3>{t}</h3><div class="s">{s}</div><div class="w"><div class="m c">{fmt(x)}</div></div></section>'
o+='</div></main></body></html>'
open(sys.argv[1],"w",encoding="utf-8").write(o); print(len(o)//1024,"KB")
