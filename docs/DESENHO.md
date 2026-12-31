# Mototáxi em Dia: desenho (30/12/2026)

Nome provisório. Telas e conversa aprovadas.

## Para quem e por quê
Base de mototáxi pequena, com motoqueiros e uma secretária. O robô tira dela o trabalho repetido (perguntar de onde, para onde,
quanto é). Ela continua mandando na fila. Venda única, sem servidor, sem IA. Endereço de passageiro fica só no aparelho.

## Limites medidos que mandam no desenho
- O robô responde pela notificação: UMA resposta por mensagem recebida. Ele não começa conversa nem manda segundo aviso.
  Por isso o motoqueiro e o "João está indo" saem pelo WhatsApp aberto com o texto pronto, e a secretária toca em enviar.
- O app não sabe se ela tocou em enviar. As telas nunca dizem "avisado"; dizem "foi chamado às 14:12".
- Localização chega como aviso, sem coordenada: o robô pede o endereço escrito.
- O robô afirma só o que está gravado: "anotada" quando a corrida foi gravada; "a base chamou o João" quando ela tocou.

## Como o motoqueiro fica sabendo (decidido)
| Caminho | Resultado |
| --- | --- |
| Secretária fala no ponto ("Já falei com ele") | Escolhido: um toque |
| WhatsApp aberto com o texto pronto ("WhatsApp de João") | Escolhido: um toque no app e um em enviar |
| Robô mandar sozinho ao motoqueiro | Não dá: só responde a quem acabou de escrever |
| Aplicativo no celular do motoqueiro | Não: exige servidor |
| SMS automático | Não: depende de plano do chip e de permissão que o Android restringe |

## Regras da fila
1. Quem volta ou chega entra no fim. Quem é mandado sai da fila.
2. Mandar outro: o primeiro continua primeiro, e a corrida fica marcada "fora da vez".
3. Corrida cancelada depois de o motoqueiro sair: ele volta ao lugar que tinha.
4. "Voltou" fecha a corrida como feita. Todo toque que muda a fila tem "Desfazer".
5. Motoqueiro na rua escolhido para a próxima: a corrida fica reservada para ele e continua em "Precisando de moto" até ele voltar.
6. Mensagem do número de um motoqueiro cadastrado: o robô fica calado.

## Preço
A base cadastra um "preço normal da corrida" (Primeiros passos). Ele vale para todo bairro da cidade; a lista de bairros e lugares
serve só para o que custa diferente. Entre dois lugares, vale o mais caro. Noite soma um valor fixo num horário. O preço fica
congelado na confirmação. Pedido do Gabriel em 31/12/2026: a corrida já sai com preço. CONFIRMAR com uma base de verdade.

O robô nunca inventa valor. A atendente combina quando:
- a base ainda não cadastrou o preço normal (o aplicativo avisa na tela Base, e o passo fica em aberto);
- a pessoa diz outra cidade (lista de municípios do IBGE, do estado e dos vizinhos, ou nome com a sigla do estado), roça, rodovia,
  povoado ou viagem. O nome da cidade vale em qualquer ponto da frase ("rua X 45 vila nova Uberlândia"). Qualquer nome de cidade solto vira pergunta, nunca preço. Nome que pode ser cidade
  ou bairro ("Santa Luzia") o robô confirma uma vez: "é bairro daqui ou outra cidade?". "Bairro Santa Luzia" não precisa;
- a pessoa disse só um nome solto depois do número ("Rua B, 10, Esperança") e não confirmou que é o bairro;
- o robô perguntou o bairro e a pessoa não soube dizer, ou o nome dito é quase igual ao de um lugar da lista (pode ter outro preço);
- é espera e volta.
Limite conhecido: povoado pequeno dito só pelo nome não está na lista do IBGE usada. A base cadastra com o preço dele.

## Abordagens de base de código
- Adega Flow 0.4.62 (`4c9a9bc4`, no ar): ESCOLHIDA. Já tem endereço, bairro com taxa, pedido com estados, som de pedido novo,
  WhatsApp aberto com texto e conversa com escrita livre.
- Rango em Dia 1.0.3: também tem entrega, mas traz a montagem de cardápio inteira para retirar.
- Lava em Dia 1.0.0: nasceu de agenda; não tem endereço, taxa nem entrega.

## Fora da primeira versão
Mapa, cálculo por quilômetro, aplicativo do motoqueiro, fiado, fila que anda sozinha, mensagem automática para cliente antigo.

## Pesquisa (30/12/2026)
- Fila: em Uberlândia chama "lista"; quem volta assina no fim, o primeiro atende, e cliente fixo de um motoqueiro fura a lista por
  costume. Bases cobram diária do motoqueiro. https://repositorio.ufu.br/bitstream/123456789/17645/1/QuandoRegrasNormas.pdf
- Preço: Uberaba não usa quilômetro (G1, 2016); bandeira 2 à noite em Bauru (2014) e Uberlândia (projeto de 2013).
- Lei 12.009/2009 (Planalto): 21 anos, 2 anos de categoria A, curso do Contran e colete. A MP 1.360/2026, que afrouxava, perdeu a
  validade em 15/09/2026. O serviço depende da prefeitura; em MG a moto vai para categoria aluguel com autorização do município.
  O app não confere documento de motoqueiro.
- Lei 12.009, art. 4: moto-frete não leva combustível, inflamável, tóxico nem galão. Gás de cozinha e galão de água só com side-car.
