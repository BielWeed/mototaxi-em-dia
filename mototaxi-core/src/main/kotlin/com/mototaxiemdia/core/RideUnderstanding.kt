package com.mototaxiemdia.core

import java.time.LocalDate
import java.util.Locale

private const val MAX_MONEY_CENTS = 10_000_00L
private const val MAX_COUNTED = 20

private val WORD_MONEY_CENTS = mapOf(
    "cinco" to 500L,
    "dez" to 1_000L,
    "quinze" to 1_500L,
    "vinte" to 2_000L,
    "trinta" to 3_000L,
    "quarenta" to 4_000L,
    "cinquenta" to 5_000L,
    "sessenta" to 6_000L,
    "setenta" to 7_000L,
    "oitenta" to 8_000L,
    "noventa" to 9_000L,
    "cem" to 10_000L,
    "duzentos" to 20_000L,
)

private val MONEY_THOUSANDS = Regex("^(\\d{1,3}(?:\\.\\d{3})+)(?:,(\\d{1,2}))?$")
private val MONEY_SIMPLE = Regex("^(\\d{1,5})(?:,(\\d{1,2})|\\.(\\d{2}))?$")
private val MONEY_PREFIX = Regex("^r\\$\\s*")
private val MONEY_SUFFIX = Regex("\\s*(?:reais|real|conto|contos|pila|pilas)$")
private val EDGE_PUNCT = Regex("^[\\s.,;!?*\"'()\\-]+|[\\s.,;!?*\"'()\\-]+$")

private val BIKE_WORD_NUMBERS = mapOf(
    "um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5,
    "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9, "dez" to 10,
)

private val COMPANION_WORDS = setOf(
    "filho", "filhos", "filha", "filhas", "esposa", "esposo", "marido", "mulher", "mae", "pai", "pais",
    "irma", "irmas", "irmao", "irmaos", "namorada", "namorado", "amiga", "amigas", "amigo", "amigos",
    "colega", "colegas", "companheiro", "companheira", "avo", "vo", "tia", "tio", "prima", "primo",
    "sobrinho", "sobrinha", "sogra", "sogro", "cunhado", "cunhada", "noivo", "noiva", "vizinho", "vizinha",
    "neto", "neta", "crianca", "criancas", "menino", "menina", "bebe", "pessoa", "pessoas", "outro", "outra",
)

private val BIKES_COUNT_REGEX = Regex(
    "\\b(so\\s+|apenas\\s+)?(\\d{1,2}|um|uma|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez)\\s+" +
        "(motos?|mototaxis?|moto\\s+taxis?|mototaxistas?|motoqueiros?|pessoas?|passageiros?)\\b",
)
private val BIKES_WE_ARE_REGEX = Regex(
    "\\b(?:somos(?:\\s+em)?|(?:estamos|tamo|tamos)\\s+em)\\s+(\\d{1,2}|dois|duas|tres|quatro|cinco|seis|sete|oito|nove|dez)\\b",
)
private val BIKES_PLUS_REGEX = Regex(
    "\\b(?:eu|mim)\\s+e\\s+mais\\s+(\\d{1,2}|um|uma|dois|duas|tres|quatro|cinco|seis|sete|oito|nove)\\b",
)
private val BIKES_ME_AND_REGEX = Regex("\\b(?:eu|mim)(?:\\s*,\\s*|\\s+e\\s+)(.+)")
private val BIKES_WITH_REGEX = Regex(
    "\\b(?:to|estou|vou|indo|estamos|tamo)\\s+com\\s+(?:(?:o|a|os|as|um|uma|meu|minha|meus|minhas)\\s+)?" +
        "(?:(\\d{1,2}|dois|duas|tres|quatro|cinco)\\s+)?([a-z]+)\\b",
)

private val NEGATION_WORDS = setOf("nao", "n", "nn", "nem", "nunca", "jamais", "sem")
private val CLAUSE_BREAKS = setOf(',', '.', ';', '!', '?', '\n')
private val LINK_REGEX = Regex("://|\\bwww\\.|\\w\\.(?:com|net|org|br|app|io|me|ly)\\b")
private val ONLY_NUMBER = Regex("^\\d+$")
private val LAUGH_ONLY = Regex("^(?:k+|h+a+(?:h+a+)*|r+s+(?:r+s+)*|a+h+a+(?:h+a+)*|e+h+e+(?:h+e+)*)$")

private val CHANGE_REGEX = Regex(
    "\\b(?:(?:tem|leva|levar|traz|trazer|preciso\\s+de|precisa\\s+de|quero|manda|com)\\s+)?troco\\s+(?:pra|para|p/|de)\\s+" +
        "(?:r\\$\\s*)?([\\d.,]+|[a-z]+)(?:\\s*(?:reais|real|conto|contos|pila|pilas))?\\b" +
        "|\\bnota\\s+de\\s+(?:r\\$\\s*)?([\\d.,]+|[a-z]+)(?:\\s*(?:reais|real|conto|contos|pila|pilas))?\\b" +
        "|\\b(?:vou\\s+pagar|pago|pagando)\\s+com\\s+(?:uma\\s+)?(?:nota\\s+de\\s+)?" +
        "(?:r\\$\\s*)?([\\d.,]+|[a-z]+)\\s*(?:reais|real|conto|contos|pila|pilas)\\b",
)
private val NO_CHANGE_REGEX = Regex("\\b(?:sem\\s+troco|nao\\s+(?:precisa|preciso|quero)\\s+(?:de\\s+)?troco)\\b")

private val ROUND_TRIP_REGEX = Regex(
    "\\bida\\s+e\\s+volta\\b" +
        "|\\bir\\s+e\\s+voltar\\b" +
        "|\\bvai\\s+e\\s+volta\\b" +
        "|\\bbate\\s+e\\s+volta\\b" +
        "|\\b(?:me\\s+)?(?:leva|levar)\\s+e\\s+(?:traz|trazer|volta|voltar)\\b" +
        "|\\b(?:espera|esperar|me\\s+espera|aguarda|aguardar|fica|ficar)[^,.!?\\n]{0,30}\\be\\s+volta(?:r)?\\b" +
        "|\\b(?:espera|esperar|aguarda|aguardar)\\s+(?:pra|para)\\s+voltar\\b" +
        "|\\bvolta(?:r)?\\s+comigo\\b",
)
private val NO_ROUND_TRIP_REGEX = Regex("\\b(?:so\\s+(?:a\\s+)?ida|apenas\\s+(?:a\\s+)?ida|sem\\s+volta|nao\\s+(?:e|eh)\\s+ida\\s+e\\s+volta)\\b")

private val ERASE_REGEX = Regex(
    "\\b(?:apagar|apaga|excluir|exclui|deletar|deleta|remover|remove|limpar|limpa|esquecer|esquece)\\s+" +
        "(?:os\\s+)?(?:meus\\s+dados|dados|meu\\s+cadastro|cadastro|meu\\s+numero|tudo\\s+meu)\\b" +
        "|\\blgpd\\b",
)

private val CANCEL_STRONG_REGEX = Regex(
    "\\b(?:cancelar|desistir|desisto|desisti)\\b" +
        // "Perto da cancela" é a porteira.
        "|(?<!\\b(?:a|da|na|pela|uma|duma|numa)\\s)\\bcancela\\b" +
        "|\\b(?:nao\\s+(?:quero|preciso|precisa|vou|vai\\s+precisar|manda|vem)\\s+mais)\\b" +
        // "Não precisa vir no portão" e "não precisa mandar troco" são recado, não desistência.
        "|\\bnao\\s+(?:precisa|preciso)\\s+(?:mandar|vir)\\b(?:(?=\\s+(?:mais|a\\s+moto|moto)\\b)" +
        "|(?![^\\n]*\\b(?:porta|portao|esquina|pode\\s+esperar|espera\\s+n[ao])\\b)(?=\\s*(?:$|[,.;!?\\n]|(?:o\\s+motoqueiro|o\\s+mototaxi|ninguem|me\\s+buscar)\\b)))" +
        "|\\b(?:peguei|consegui)\\s+carona\\b" +
        "|\\bdeixa\\s+(?:quieto|pra\\s+la)\\b" +
        "|\\b(?:ja\\s+peguei|chamei)\\s+outr[oa]\\b",
)
private val CANCEL_DENY_REGEX = Regex("\\b(?:deixar\\s+marcad[ao]|nao\\s+(?:e\\s+pra\\s+)?(?:cancelar|cancela|desisti|desistir))\\b")

private val WHERE_REGEX = Regex(
    "\\b(?:cade|kd|kde)\\b" +
        "|\\be\\s+agora\\b" +
        "|\\b(?:ja\\s+)?(?:ta|esta)\\s+(?:vindo|a\\s+caminho|chegando|perto|longe)\\b" +
        "|\\bja\\s+(?:saiu|mandou|mandaram|chamou|chamaram)\\b" +
        "|\\bchamou\\s+alguem\\b" +
        "|\\b(?:vai\\s+demorar|demora\\s+muito|quanto\\s+tempo\\s+(?:demora|falta)|falta\\s+muito)\\b" +
        "|\\b(?:qual\\s+a\\s+previsao|previsao|que\\s+horas\\s+chega)\\b" +
        "|\\b(?:quem\\s+vem|quem\\s+vai\\s+vir|qual\\s+motoqueiro|foi\\s+chamado)\\b" +
        "|\\b(?:status|situacao\\s+da\\s+corrida|como\\s+(?:ta|esta)\\s+minha\\s+corrida|minha\\s+corrida|meu\\s+pedido)\\b" +
        "|\\b(?:a\\s+moto|o\\s+motoqueiro|motoqueiro|mototaxi)\\s+nao\\s+(?:chegou|veio|apareceu)\\b" +
        "|\\b(?:to|estou)\\s+esperando\\s+(?:a\\s+moto|o\\s+motoqueiro|faz\\s+tempo)\\b" +
        "|\\bfaz\\s+tempo\\s+que\\s+pedi\\b",
)

private val ATTENDANT_REGEX = Regex(
    "\\b(?:falar|conversar|passa|passar|chama|chamar|transferir)\\s+(?:com\\s+|pra\\s+|para\\s+)?" +
        "(?:a\\s+|o\\s+|um\\s+|uma\\s+)?(?:atendente|secretaria|humano|pessoa|alguem|base|central|dono|responsavel|voces)\\b" +
        "|\\batendimento\\s+humano\\b" +
        "|^(?:por\\s+favor\\s+)?(?:a\\s+|o\\s+)?(?:atendente|secretaria|humano|telefonista|operadora)(?:\\s+por\\s+favor)?$",
)

private val PRICE_REGEX = Regex(
    "\\b(?:quanto|qto|qnt|qnto)\\s+(?:que\\s+|q\\s+)?(?:fica|e|eh|ta|esta|custa|sai|cobra|cobram|da|valor)\\b" +
        "|\\b(?:fica|custa|sai|ta|da)\\s+(?:quanto|qto|qnt|qnto)\\b" +
        "|\\bqual\\s+(?:e\\s+|eh\\s+)?(?:o\\s+)?(?:valor|preco)\\b" +
        "|\\b(?:saber|ver|ver\\s+o|consultar)\\s+(?:o\\s+)?(?:preco|valor|valores)\\b" +
        "|\\b(?:valor|preco)\\s+(?:da\\s+corrida|de\\s+uma\\s+corrida|pro|pra|para|do|da|de)\\b" +
        "|\\btabela\\s+de\\s+precos?\\b" +
        "|^(?:qual\\s+)?(?:o\\s+)?(?:preco|valor|valores|tarifa)$",
)

/* "Ponto de entrega" e "rua da entrega" são nome de lugar, e não pedido de encomenda. */
private val PARCEL_STRONG_REGEX = Regex("(?<!\\b(?:ponto|rua|posto|local|portao|setor|loja) (?:de|da|das|do) )\\b(?:encomenda|encomendas|entregar|entrega|entregas|motofrete|moto\\s+frete|frete)\\b")

internal val PARCEL_OBJECTS = setOf(
    "documento", "documentos", "remedio", "remedios", "chave", "chaves", "sacola", "sacolas", "caixa", "caixas",
    "pacote", "pacotes", "envelope", "envelopes", "marmita", "marmitas", "comida", "compra", "compras",
    "roupa", "roupas", "celular", "carregador", "carteira", "dinheiro", "exame", "exames", "receita",
    "peca", "pecas", "ferramenta", "ferramentas", "bolo", "presente", "flor", "flores", "oculos", "cartao",
    "boleto", "nota", "folha", "pasta", "mochila", "bolsa", "mala", "papel", "papeis", "objeto", "coisa",
    "produto", "pedido", "lanche", "pizza", "agua", "gas", "combustivel", "gasolina", "galao", "livro",
    "caderno", "material", "mercadoria", "equipamento", "copia", "chaveiro", "sapato", "tenis",
)

private val PARCEL_VERB_OBJ_REGEX = Regex(
    "\\b(levar|entregar|buscar|pegar|mandar|enviar|trazer|retirar|deixar)\\s+" +
        "(?:(um|uma|uns|umas|o|a|os|as|meu|minha|meus|minhas)\\s+)?([a-z]+)\\b",
)

private val RIDE_REGEX = Regex(
    "\\b(?:moto|motos|mototaxi|mototaxis|moto\\s+taxi|moto\\s+taxis|mototaxista|motoqueiro|corrida|corridas)\\b" +
        "|\\b(?:me\\s+busca|me\\s+buscar|me\\s+pega|me\\s+pegar|me\\s+leva|me\\s+levar)\\b" +
        "|\\b(?:quero|preciso|gostaria\\s+de)\\s+ir\\b",
)

private val MOTO_TAXI_PREFIX_REGEX = Regex("\\b(?:mototaxi|moto\\s+taxi)\\b")

private val HOME_REGEX = Regex(
    "\\b(?:daqui\\s+(?:de|em)\\s+casa|aqui\\s+(?:em|na\\s+minha|na|de)\\s+casa|na\\s+minha\\s+casa|" +
        "da\\s+minha\\s+casa|de\\s+casa|em\\s+casa)\\b" +
        "|\\b(?:no\\s+mesmo\\s+lugar|mesmo\\s+lugar|no\\s+mesmo\\s+endereco|mesmo\\s+endereco|" +
        "endereco\\s+de\\s+sempre|o\\s+de\\s+sempre|o\\s+da\\s+ultima\\s+vez|onde\\s+sempre)\\b",
)
private val WRITTEN_STREETS = setOf("rua", "av", "avenida", "travessa", "alameda", "praca", "beco", "viela", "estrada", "rodovia")
private val HOME_AS_DEST_BEFORE = Regex(
    "(?:\\b(?:ir|para|pra|pro|ate|levar|leva|volta|voltar|deixar|deixa|entregar|entrega|trazer|traz|nao\\s+estou|nao\\s+to|nao\\s+ta)\\s+)$",
)
private val HOME_FOLLOWED_BY_NUMBER = Regex("^\\s*\\d")

private val STREET_TYPES = setOf(
    "rua", "r", "av", "avenida", "travessa", "tv", "alameda", "praca", "estrada", "rodovia", "beco", "viela", "largo",
)
private val STREET_NUMBER_LABELS = setOf("n", "num", "numero", "nro", "nº", "n°")
private val COMPLEMENT_LABELS = setOf(
    "casa", "cs", "ap", "apt", "apto", "apartamento", "bloco", "bl", "sala", "sl", "lote", "lt", "quadra", "qd", "andar", "km",
)
private val MONTHS = setOf(
    "janeiro", "fevereiro", "marco", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
)
private val AFTER_PLACE_WORDS = COMPLEMENT_LABELS + setOf(
    "fundos", "frente", "perto", "proximo", "esquina", "portao", "cor", "em", "na", "no", "ao",
)
/** Depois destas palavras vem um ponto de referência, não o bairro: "perto do hospital" não é ir ao hospital. */
private val REFERENCE_WORDS = setOf(
    "perto", "proximo", "proxima", "atras", "frente", "lado", "sentido", "referencia", "depois", "antes", "esquina",
)
private val LOWERCASE_TITLE_WORDS = setOf(
    "de", "da", "do", "das", "dos", "e", "em", "no", "na", "nos", "nas", "a", "o", "as", "os",
    "ao", "aos", "à", "às", "com", "sem", "por", "para", "pra", "pro",
)
private val PLACE_PREPOSITIONS = setOf("no", "na", "nos", "nas", "do", "da", "dos", "das", "de", "em", "ao", "aos", "a", "o", "as", "os")
private val LOCATION_PREFIX_VERB = Regex("^(?:to|tô|estou)\\s+(?=(?:na|no|em|aqui|perto)\\b)", RegexOption.IGNORE_CASE)

/** "Subindo pro posto", "de frente pra praça", "saída pra Araguari": é referência do lugar, e não ligação com o destino. */
internal const val NOT_AFTER_REFERENCE = "(?<!\\b(?:frente|saida|saída|entrada|estrada|subindo|subida|descendo|descida|sentido|rumo|caminho|virado|virada|que da|que vai) )"

/* Sinal de que a frase pode ter mais que a busca (até um "no" solto): aí ela não vira busca inteira, e o robô pergunta qual é. */
private val FROM_TO_DEST_SEP = Regex(
    "\\s+(?:para(?:\\s+ir\\s+(?:no|na|em|pro|pra|para))?|" +
        "pra(?:\\s+ir\\s+(?:no|na|em|pro|pra|para))?|pro|ate(?:\\s+(?:o|a|no|na))?|ao|no|na)\\s+",
)

private val EXPLICIT_PICKUP_AND_DEST = Regex(
    "\\b(?:(?:me\\s+)?(?:busca|buscar|pega|pegar|retirar|retira)(?:\\s+(?:um|uma|o|a|meu|minha)\\s+[a-z]+)?|saindo|to|estou)\\s+" +
        "(?:aqui\\s+)?(?:(?=(?:em|na)\\s+frente\\b|perto\\b)|(?:em|no|na|de|do|da)\\s+)(.+?)" +
        "(?:(?:\\s*,\\s*|\\s+e\\s+)(?:(?:me\\s+)?(?:leva|levar|entregar|entrega|trazer|traz|ir|vou)\\s+(?:(?:para|pra|pro|no|na|em|ate|ao)\\s+|(?=aqui\\s+em\\s+casa\\b))|" +
        "(?=aqui\\s+em\\s+casa\\b))|" +
        "(?:\\s*,\\s*|\\s+e\\s+|\\s+)$NOT_AFTER_REFERENCE(?:para|pra|pro|ate)\\s+(?:ir\\s+(?:no|na|em)\\s+)?)([^!?\\n]+)",
)

private val EXPLICIT_PICKUP_ONLY = Regex(
    "\\b(?:(?:me\\s+)?(?:busca|buscar|pega|pegar|retirar|retira)(?:\\s+(?:um|uma|o|a|meu|minha)\\s+[a-z]+)?|saindo|to|estou)\\s+" +
        "(?:(?=(?:em|na)\\s+frente\\b|perto\\b)|(?:em|no|na|de|do|da)\\s+)([^!?\\n]+)",
)

// Tenta separador forte de destino (para/pra/pro/ate/ao) antes de "no/na", para não quebrar "da rua x no centro pra rodoviaria".
private val EXPLICIT_ORIGIN_DEST_STRONG = Regex(
    "(?:^|[,.!?\\s])(?:saindo\\s+)?(?:de|do|da)\\s+(.+?)\\s+$NOT_AFTER_REFERENCE" +
        "(?:(?:para|pra)\\s+ir\\s+(?:no|na|em|pro|pra|para)|(?:para|pra)(?:\\s+(?:o|a))?|" +
        "pro|ate(?:\\s+(?:o|a))?)\\s+([^!?\\n]+)",
)
/** "Quero ir da rodoviária na entrada pro bar": com o verbo de ir e a origem ditos, a última ligação separa mesmo depois de "entrada". */
private val GO_VERB = Regex("\\b(?:leva|levar|leve|vou|vamos|ir|indo)\\b")
private val GOING_FROM = Regex("(?:^|[,.!?\\s])(?:quero|queria|preciso|vou)\\s+ir\\s+(?:de|do|da)\\s")
private val EXPLICIT_GO_FROM = Regex("(?:^|[,.!?\\s])(?:de|do|da)\\s+(.+)\\s+(?:para|pra|pro)(?:\\s+(?:o|a))?\\s+([^!?\\n]+)")
private val EXPLICIT_ORIGIN_DEST_SOFT = Regex(
    "(?:^|[,.!?\\s])(?:saindo\\s+)?(?:de|do|da)\\s+(.+?)\\s+(?:no|na)\\s+([^!?\\n]+)",
)

/** "quero ir pra boa vista saindo da casa da maria no centro": o destino veio antes e tudo o que segue é a busca. */
private val THEN_LEAVING_FROM = Regex(
    "(?:\\s*,\\s*|\\s+)(?:e\\s+|mas\\s+)?(?:eu\\s+)?(?:vou\\s+)?(?:saindo|sair|saio|partindo|to|estou)\\s+(?:(?:aqui|agora|hoje|cedo|ja)\\s+)*(?:de|do|da|dos|das|no|na|nos|nas|em)\\s+([^!?\\n]+)$",
)
private val STOP_ON_THE_WAY = Regex("\\b(?:passando|passar|passa|parando|parar|depois)\\b")
private val LEAVING = Regex("\\s*,?\\s+(?:e\\s+)?(?:eu\\s+)?(?:vou\\s+)?(?:saindo|saio|partindo)\\b")
private val GOING_TO = Regex("\\b(?:ir|vou|indo|leva|levar|corrida|moto|mototaxi)\\b")

/** "quero uma moto na rua goias 120, bairro vila nova, para a rodoviaria": a moto é pedida no lugar da busca. */
private val BIKE_AT = Regex(
    "(?:^|\\b(?:quero|queria|manda|mandar|mande|preciso|chama|chamar|pede|pedir|envia|enviar|gostaria)\\s+(?:de\\s+)?(?:me\\s+)?)(?:(?:uma?|\\d+|duas|dois|tres)\\s+)?(?:motos?|mototaxis?|moto\\s+taxis?|motoqueiro)\\s+(?:(?:urgente|agora|hoje|rapido|por\\s+favor|aqui|ai)[\\s,]+)*(?:na|no|em)\\s+([^!?\\n]+)$",
)
private val THEN_TO = Regex(
    "(?:\\s*,\\s*|\\s+)(?:e\\s+)?(?:(?:me\\s+)?(?:leva|levar)\\s+|(?:quero\\s+|preciso\\s+)?ir\\s+|vou\\s+|indo\\s+)?$NOT_AFTER_REFERENCE(?:para|pra|pro|ate)\\s+(?:ir\\s+(?:no|na|em|pra|pro|para)\\s+)?" +
        "|(?:\\s*,\\s*|\\s+)(?:e\\s+)?(?:me\\s+leva|(?:quero\\s+|preciso\\s+)?ir|vou)\\s+(?:no|na|em|ao)\\s+",
)

/** Depois destas palavras, "do centro no hospital" é mesmo origem e destino. */
private val BEFORE_ORIGIN = setOf(
    "moto", "motos", "mototaxi", "corrida", "uma", "um", "quero", "queria", "preciso", "vou", "ir", "indo", "sair", "sai", "saio", "saindo", "sou", "to", "estou", "e", "agora",
    "quanto", "custa", "fica", "cobra", "cobram", "preco", "valor", "taxa", "favor", "oi", "ola", "dia", "tarde", "noite",
)

/** "Sou a mariana", "aqui é a mariana", "leva a mariana", "dona aparecida" são gente. "Me leva a mariana" e "corrida a santos" são viagem. */
private val PERSON_BEFORE = Regex("(?:\\b(?:sou|eh|dona|seu|sra|sr|nome e|me chamo)|\\b(?:sou|eh?|aqui)\\s+[ao]|(?<!\\bme\\s)\\b(?:leva|levar|busca|buscar|pega|pegar)\\s+[ao])$")
/** "Vou viajar, me leva do centro pra rodoviaria": a viagem é depois, a corrida é daqui. */
private val VIAJAR_E_PEDIR = Regex("\\bvou\\s+viajar(?:\\s+(?:hoje|agora|amanha))?\\s*,?\\s*(?:e\\s+)?(?=me\\b)")
private val ASKING_WORDS = setOf("quero", "queria", "preciso", "moto", "motos", "mototaxi", "leva", "levar", "busca", "manda")
private val OUTSIDE_WORDS = setOf("cidade", "distrito", "viajando", "rodovia", "br", "mg", "km")
private val DEST_WORD = Regex("\\b(?:para|pra|pro|ate)\\b|\\b(?:ir|vou|indo|leva|levar)\\s+(?:no|na|em|ao)\\b")
private val NO_WORD = Regex("\\b(?:nao|nem|n)\\b")

private val STREET_THEN_DEST = Regex(
    "\\b((?:rua|r\\.?|av\\.?|avenida|travessa|tv\\.?|alameda|praca|estrada|rodovia|beco|viela)\\s+[^,.!?\\n]+?)" +
        "(?:\\s*,\\s*(?:e\\s+)?(?:na\\s+verdade\\s+)?(?:vou|ir|indo|quero\\s+ir|preciso\\s+ir)?\\s*|\\s+(?:vou|ir|indo)\\s+|\\s+)" +
        "$NOT_AFTER_REFERENCE(?:para(?:\\s+(?:o|a))?|pra(?:\\s+ir\\s+(?:no|na|em))?|pro|ate(?:\\s+(?:o|a))?|ir\\s+(?:no|na|em))\\s+([^!?\\n]+)",
)

private val DEST_ONLY_REGEX = Regex(
    "(?:^|[,.!?\\s])(?:(?:vou|ir|indo)\\s+(?:no|na|em|para|pra|pro|ate|ao)" +
        "|(?:levar|leva|entregar|entrega|mandar|enviar|deixar)(?:\\s+(?:um|uma|o|a|meu|minha)\\s+[a-z]+)?\\s+" +
        "(?:no|na|em|para|pra|pro|ate|ao)" +
        "|$NOT_AFTER_REFERENCE(?:para|pra)\\s+ir\\s+(?:no|na|em|para|pra|pro)" +
        "|$NOT_AFTER_REFERENCE(?:para(?!\\s+em\\b)|pra|pro|ate))\\s+([^!?\\n]+)",
)

private val NON_PLACE_SINGLE_WORDS = setOf(
    "mim", "voce", "vc", "vcs", "nos", "gente", "ele", "ela", "eles", "elas", "la", "ca", "aqui", "ai", "ali",
    "agora", "hoje", "amanha", "depois", "antes", "mais", "menos", "nada", "tudo", "algo", "alguem", "ninguem",
    "atendente", "secretaria", "humano", "moto", "motos", "mototaxi", "motoqueiro", "corrida", "encomenda",
    "entrega", "preco", "valor", "troco", "dinheiro", "pix", "cartao", "cancelar", "desistir", "confirmar",
    "sim", "nao", "onde", "quando", "como", "quanto", "qual", "que", "quem", "por", "favor", "obrigado",
    "obrigada", "valeu", "kkkk", "haha", "rs", "cima", "baixo", "fora", "dentro", "frente", "tras",
    "eu", "minha", "meu", "meus", "minhas", "outro", "outra", "hora", "tarde", "manha", "noite",
    "casa", "isso", "esse", "essa", "aquilo", "verdade", "pensar", "ver", "saber",
)

private val NON_PLACE_STARTS = setOf(
    "ir", "pedir", "cancelar", "saber", "ver", "falar", "conversar", "marcar", "agendar", "confirmar",
    "desistir", "pagar", "esperar", "voltar", "buscar", "levar", "entregar", "mandar", "chamar", "pegar",
    "mim", "eu", "voce", "vc", "nos", "gente", "troco", "atendente", "secretaria", "que", "quem", "onde",
)

private val CLEAN_LEADING_FILLERS = Regex(
    "^(?:(?:e|mas|so|que|ai|entao|por\\s+favor|pfv|pf|aqui|ali|la)[\\s,.:;!?-]+)+",
)
private val CLEAN_TRAILING_FILLERS = Regex(
    "(?:[\\s,.:;!?-]+(?:por\\s+favor|pfv|pf|obrigado|obrigada|valeu|vlw|ta|ok|blz|beleza|pra|pro|para|ate|no|na|em|ao))+$",
)
private val CLEAN_BIKE_PHRASE = Regex(
    "\\b(?:(?:preciso\\s+de|quero|manda|mandar|chama|chamar)\\s+)?" +
        "(?:\\d{1,2}|um|uma|dois|duas|tres|quatro|cinco)\\s+(?:motos?|mototaxis?|moto\\s+taxis?|pessoas?|passageiros?)\\b" +
        "|\\b(?:(?:pra|para)\\s+)?(?:eu|mim)\\s+(?:,|e)\\s+(?:(?:o|a|os|as|um|uma|meu|minha|meus|minhas)\\s+)?[a-z]+" +
        "(?:\\s+e\\s+(?:(?:o|a|os|as|meu|minha|meus|minhas)\\s+)?[a-z]+)*\\b",
)
private val CLEAN_LEADING_COMMAND = Regex(
    "^(?:(?:quanto|qto|qnt|qnto)\\s+(?:que\\s+|q\\s+)?(?:fica|e|eh|ta|esta|custa|sai|cobra|da)" +
        "|qual\\s+(?:e\\s+|eh\\s+)?(?:o\\s+)?(?:valor|preco)(?:\\s+da\\s+corrida)?" +
        "|(?:o\\s+)?(?:valor|preco)(?:\\s+da\\s+corrida)?" +
        "|(?:manda|mandar|quero|preciso\\s+de|preciso|chama|chamar|pede|pedir|pode\\s+mandar|gostaria\\s+de)\\s+" +
        "(?:(?:uma?|\\d+|duas|dois|tres)\\s+)?(?:motos?|mototaxis?|moto\\s+taxi|corrida|encomenda|entrega)" +
        "|(?:quero|preciso|gostaria\\s+de)(?=\\s+ir\\b))\\b[\\s,.:;-]*",
)

object RideUnderstanding {

    /** Lê o que uma frase solta disse. Na dúvida, deixa o campo vazio ou `whenUnclear = true`. */
    fun read(text: String, places: List<Place>, now: Long, zoneId: String, day: LocalDate? = null): Understanding {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || isClearYes(trimmed)) return Understanding()

        val activeNames = places.filterNot { it.archived }.map { it.name }
        if (smallTalkOnly(trimmed, activeNames, yesCounts = true) != null) return Understanding()

        val talk = splitSmallTalk(trimmed, activeNames)
        val core = (if (talk.kind != null) talk.rest else trimmed).trim()
        if (core.isEmpty() || isClearYes(core)) return Understanding()

        val prefixRemoved = if (talk.kind != null) {
            val idx = trimmed.indexOf(core)
            if (idx > 0) trimmed.substring(0, idx) else ""
        } else {
            ""
        }
        val hadMotoTaxiPrefix = prefixRemoved.isNotEmpty() && MOTO_TAXI_PREFIX_REGEX.containsMatchIn(normalizeWords(prefixRemoved))

        val lowerCore = core.lowercase(Locale.ROOT)
        if (LINK_REGEX.containsMatchIn(lowerCore)) return Understanding()

        val norm = normalizedText(core)
        val plain = norm.plain
        val lettersOnly = plain.filter { it.isLetter() }
        if (lettersOnly.isEmpty() || ONLY_NUMBER.matches(plain.trim()) || LAUGH_ONLY.matches(lettersOnly)) {
            return Understanding()
        }

        val intentResult = detectIntent(plain)
        if (intentResult.intent == Understanding.Intent.CANCEL ||
            intentResult.intent == Understanding.Intent.ERASE ||
            intentResult.intent == Understanding.Intent.WHERE_IS_IT ||
            intentResult.intent == Understanding.Intent.ATTENDANT
        ) {
            return Understanding(intent = intentResult.intent)
        }
        if (intentResult.intent == null && intentResult.negated) {
            return Understanding()
        }

        val change = extractChange(norm)
        val roundTripRanges = extractRoundTrip(norm)
        val bikesCount = bikes(core)
        val whenParse = WhenReader.parse(core, now, zoneId, day)

        val consumed = buildList {
            change?.second?.let(::add)
            addAll(roundTripRanges)
            whenParse?.ranges?.let(::addAll)
        }
        val withoutAux = norm.removeRanges(consumed)
        val placeNorm = normalizedText(withoutAux)

        val homeMatches = findHomePickupRanges(placeNorm.plain)
        val placeText = placeNorm.removeRanges(homeMatches)

        val saidHome = homeMatches.isNotEmpty()
        val atHome = extractPlaces(placeText, places, pickupIsHome = saidHome)
        // "Rua Bahia 45, em casa": a pessoa escreveu o endereço. Usar o da última vez mandaria a moto ao lugar errado.
        val wroteStreet = saidHome && streetCount(placeText) > streetCount(atHome.second?.text.orEmpty())
        // "De casa em uberlândia", "minha casa na roça": não é a casa de sempre, e o lugar dito não pode sumir.
        val homeIsOutside = atHome.first?.text?.let { said ->
            // Bairro com nome de cidade ("aqui em casa no bairro planalto") continua sendo a casa de sempre.
            splitWords(said).any(::isRuralPlace) || (atHome.first?.place == null && splitWords(said).first() != "bairro" && namesCity(said))
        } == true
        val pickupIsHome = saidHome && !wroteStreet && !homeIsOutside
        val (rawPickup, rawDropoff) = if (wroteStreet) extractPlaces(placeText, places, pickupIsHome = false) else atHome
        val pickup = if (pickupIsHome) null else rawPickup
        val dropoff = rawDropoff

        val finalIntent = when {
            intentResult.intent != null -> intentResult.intent
            hadMotoTaxiPrefix && (pickup != null || dropoff != null || pickupIsHome || whenParse != null || bikesCount != null) ->
                Understanding.Intent.RIDE
            else -> null
        }

        return Understanding(
            intent = finalIntent,
            pickup = pickup,
            dropoff = dropoff,
            pickupIsHome = pickupIsHome,
            scheduledAt = whenParse?.result?.at,
            whenUnclear = whenParse?.result?.unclear == true,
            bikes = bikesCount,
            changeForCents = change?.first,
            roundTrip = roundTripRanges.isNotEmpty(),
            parcelWhat = if (finalIntent == Understanding.Intent.PARCEL) intentResult.parcelWhat else "",
        )
    }

    /**
     * "rua goias 120 centro" -> "Rua Goias, 120, Centro" com o lugar da lista ("Rodoviária" traz o acento da lista).
     * Só arruma maiúscula e vírgula; nunca inventa palavra nem acento que não venha da lista.
     */
    fun address(text: String, places: List<Place>): FoundPlace {
        val cleaned = stripAuxForAddress(text)
        if (cleaned.isEmpty()) return FoundPlace("", null)

        when (val whole = PlaceSearch.find(cleaned, places)) {
            is PlaceSearch.Match.One -> return FoundPlace(whole.place.name, whole.place)
            is PlaceSearch.Match.Doubt -> return FoundPlace(formatWords(cleaned, numIdx = null, placeMatch = null), null)
            is PlaceSearch.Match.None -> Unit
        }

        val spans = wordSpans(cleaned)
        if (spans.isEmpty()) return FoundPlace("", null)

        val numIdx = findStreetNumberIndex(spans)
        val placeMatch = findTailPlace(cleaned, spans, numIdx, places)
        val formatted = formatWords(cleaned, numIdx, placeMatch)
        // "bairro santa rita, rua das flores 80": o bairro veio antes da rua.
        val place = placeMatch?.second ?: areaSaidIn(cleaned, "")?.let { findUniquePlace(it, places) }
        return FoundPlace(formatted, place)
    }

    /** A mesma frase sem a hora marcada: "rua goias 120 centro, as 17:30" -> "rua goias 120 centro". */
    internal fun withoutWhen(text: String, now: Long, zoneId: String): String =
        WhenReader.parse(text, now, zoneId)?.let { EDGE_PUNCT.replace(normalizedText(text).removeRanges(it.ranges), "").trim() } ?: text

    /** A frase sem troco, volta, hora e "2 motos", que são lidos à parte: o que sobra é o que pode falar de lugar. */
    internal fun placeTalk(text: String, now: Long, zoneId: String): String {
        val norm = normalizedText(text)
        val ranges = listOfNotNull(extractChange(norm)?.second) + extractRoundTrip(norm) + WhenReader.parse(text, now, zoneId)?.ranges.orEmpty()
        return norm.removeRanges(ranges)
    }

    /** Lê valor em reais para centavos: "50", "50,00", "R$ 50", "50 reais", "cinquenta". */
    fun money(text: String): Long? {
        // "-50" não é cinquenta reais.
        if (text.trimStart().startsWith("-")) return null
        val trimmed = EDGE_PUNCT.replace(text, "").trim()
        if (trimmed.isEmpty()) return null
        var plain = normalizeWords(trimmed)
        plain = MONEY_PREFIX.replace(plain, "")
        plain = MONEY_SUFFIX.replace(plain, "").trim()
        if (plain.isEmpty()) return null

        WORD_MONEY_CENTS[plain]?.let { return it }

        MONEY_THOUSANDS.matchEntire(plain)?.let { m ->
            val reais = m.groupValues[1].replace(".", "").toLongOrNull() ?: return null
            val cents = parseCentsPart(m.groupValues[2]) ?: return null
            return validMoneyCents(reais, cents)
        }
        MONEY_SIMPLE.matchEntire(plain)?.let { m ->
            val reais = m.groupValues[1].toLongOrNull() ?: return null
            val frac = m.groupValues[2].ifEmpty { m.groupValues[3] }
            val cents = parseCentsPart(frac) ?: return null
            return validMoneyCents(reais, cents)
        }
        return null
    }

    /** "2 motos", "duas motos", "eu e minha filha" = 2. Artigo indefinido ("uma moto") devolve null. */
    fun bikes(text: String): Int? {
        if (text.isBlank()) return null
        val plain = normalizeWords(text)

        for (match in BIKES_COUNT_REGEX.findAll(plain)) {
            if (isNegated(plain, match.range.first)) continue
            val explicitOnly = match.groupValues[1].isNotEmpty()
            val qtyToken = match.groupValues[2]
            val unit = match.groupValues[3]
            val count = qtyToken.toIntOrNull() ?: BIKE_WORD_NUMBERS[qtyToken] ?: continue
            if (count !in 1..MAX_COUNTED) continue
            val isPeopleUnit = unit.startsWith("pessoa") || unit.startsWith("passageir")
            // "uma pessoa" em "falar com uma pessoa" não é quantidade; "uma moto" sem "só" é só artigo.
            if (count == 1 && (isPeopleUnit || (qtyToken in setOf("um", "uma") && !explicitOnly))) continue
            return count
        }

        BIKES_WE_ARE_REGEX.find(plain)?.let { match ->
            if (!isNegated(plain, match.range.first)) {
                val count = match.groupValues[1].toIntOrNull() ?: BIKE_WORD_NUMBERS[match.groupValues[1]]
                if (count != null && count in 2..MAX_COUNTED) return count
            }
        }

        BIKES_PLUS_REGEX.find(plain)?.let { match ->
            if (!isNegated(plain, match.range.first)) {
                val extra = match.groupValues[1].toIntOrNull() ?: BIKE_WORD_NUMBERS[match.groupValues[1]]
                if (extra != null && 1 + extra in 2..MAX_COUNTED) return 1 + extra
            }
        }

        BIKES_ME_AND_REGEX.find(plain)?.let { match ->
            if (!isNegated(plain, match.range.first)) {
                val companions = countCompanions(match.groupValues[1])
                if (companions > 0 && 1 + companions <= MAX_COUNTED) return 1 + companions
            }
        }

        BIKES_WITH_REGEX.find(plain)?.let { match ->
            if (!isNegated(plain, match.range.first)) {
                val word = match.groupValues[2]
                if (word in COMPANION_WORDS) {
                    val qtyText = match.groupValues[1]
                    val extra = if (qtyText.isEmpty()) 1 else (qtyText.toIntOrNull() ?: BIKE_WORD_NUMBERS[qtyText] ?: 1)
                    if (1 + extra in 2..MAX_COUNTED) return 1 + extra
                }
            }
        }

        return null
    }

    private fun countCompanions(tail: String): Int {
        // Para na primeira pausa forte de frase para não misturar com o resto da mensagem.
        val clause = tail.split(Regex("[.!?;\\n]|\\b(?:pro|pra|para|no|na|do|da|em|as|amanha|hoje|troco)\\b")).first()
        val parts = clause.split(Regex("\\s*,\\s*|\\s+e\\s+"))
        var total = 0
        for (part in parts) {
            val tokens = splitWords(part)
            if (tokens.isEmpty()) continue
            val companionIdx = tokens.indexOfFirst { it in COMPANION_WORDS }
            if (companionIdx < 0) continue
            val before = tokens.take(companionIdx)
            val num = before.lastNotNullOfOrNull { it.toIntOrNull() ?: BIKE_WORD_NUMBERS[it] } ?: 1
            total += num
        }
        return total
    }

    private data class IntentDetection(val intent: Understanding.Intent?, val parcelWhat: String = "", val negated: Boolean = false)

    private fun detectIntent(plain: String): IntentDetection {
        var sawNegated = false

        ERASE_REGEX.find(plain)?.let { m ->
            if (!isNegated(plain, m.range.first)) return IntentDetection(Understanding.Intent.ERASE)
            sawNegated = true
        }

        if (!CANCEL_DENY_REGEX.containsMatchIn(plain)) {
            CANCEL_STRONG_REGEX.find(plain)?.let { m ->
                val isSelfNegatedPhrase = m.value.startsWith("nao ")
                if (isSelfNegatedPhrase || !isNegated(plain, m.range.first)) {
                    return IntentDetection(Understanding.Intent.CANCEL)
                }
                sawNegated = true
            }
        } else {
            sawNegated = true
        }

        val rideMatch = RIDE_REGEX.findAll(plain).firstOrNull { !isNegated(plain, it.range.first) }
        val rideNegated = rideMatch == null && RIDE_REGEX.containsMatchIn(plain)
        if (rideNegated) sawNegated = true

        // "manda uma moto que não demore" pede corrida, não pergunta onde a moto está.
        WHERE_REGEX.find(plain)?.let { m ->
            val onlyDelayOnNewRide = rideMatch != null && (m.value.contains("demor"))
            if (!onlyDelayOnNewRide && (!isNegated(plain, m.range.first) || m.value.contains("nao "))) {
                return IntentDetection(Understanding.Intent.WHERE_IS_IT)
            }
        }

        ATTENDANT_REGEX.find(plain)?.let { m ->
            if (!isNegated(plain, m.range.first)) return IntentDetection(Understanding.Intent.ATTENDANT)
            sawNegated = true
        }

        PRICE_REGEX.find(plain)?.let { m ->
            if (!isNegated(plain, m.range.first)) return IntentDetection(Understanding.Intent.PRICE)
            sawNegated = true
        }

        val parcel = detectParcel(plain)
        if (parcel != null) return parcel
        if (PARCEL_STRONG_REGEX.containsMatchIn(plain)) sawNegated = true

        if (rideMatch != null) return IntentDetection(Understanding.Intent.RIDE)

        return IntentDetection(intent = null, negated = sawNegated)
    }

    private fun detectParcel(plain: String): IntentDetection? {
        for (match in PARCEL_VERB_OBJ_REGEX.findAll(plain)) {
            val obj = match.groupValues[3]
            if (obj in PARCEL_OBJECTS) {
                if (isNegated(plain, match.range.first)) return IntentDetection(intent = null, negated = true)
                return IntentDetection(Understanding.Intent.PARCEL, parcelWhat = obj)
            }
        }
        PARCEL_STRONG_REGEX.find(plain)?.let { m ->
            if (isNegated(plain, m.range.first)) return IntentDetection(intent = null, negated = true)
            val obj = PARCEL_VERB_OBJ_REGEX.findAll(plain)
                .map { it.groupValues[3] }
                .firstOrNull { it in PARCEL_OBJECTS }
                .orEmpty()
            return IntentDetection(Understanding.Intent.PARCEL, parcelWhat = obj)
        }
        return null
    }

    private fun isNegated(plain: String, matchStart: Int): Boolean {
        if (matchStart <= 0) return false
        var clauseStart = matchStart - 1
        while (clauseStart >= 0 && plain[clauseStart] !in CLAUSE_BREAKS) clauseStart--
        val before = plain.substring(clauseStart + 1, matchStart)
        val recent = splitWords(before).takeLast(4)
        return recent.any { it in NEGATION_WORDS }
    }

    private fun extractChange(norm: NormalizedText): Pair<Long, IntRange>? {
        if (NO_CHANGE_REGEX.containsMatchIn(norm.plain)) return null
        val match = CHANGE_REGEX.find(norm.plain) ?: return null
        if (isNegated(norm.plain, match.range.first)) return null
        val rawValue = match.groupValues[1].ifEmpty { match.groupValues[2] }.ifEmpty { match.groupValues[3] }
        val cents = money(rawValue) ?: return null
        return cents to match.range
    }

    private fun extractRoundTrip(norm: NormalizedText): List<IntRange> {
        if (NO_ROUND_TRIP_REGEX.containsMatchIn(norm.plain)) return emptyList()
        return ROUND_TRIP_REGEX.findAll(norm.plain)
            .filterNot { isNegated(norm.plain, it.range.first) }
            .map { it.range }
            .toList()
    }

    private fun streetCount(text: String): Int = wordsOf(text).count { it in WRITTEN_STREETS }

    private fun findHomePickupRanges(plain: String): List<IntRange> {
        val ranges = mutableListOf<IntRange>()
        for (match in HOME_REGEX.findAll(plain)) {
            val before = plain.substring(0, match.range.first)
            val after = plain.substring(match.range.last + 1)
            if (HOME_AS_DEST_BEFORE.containsMatchIn(before) || HOME_FOLLOWED_BY_NUMBER.containsMatchIn(after)) continue
            if (isNegated(plain, match.range.first)) continue
            ranges += match.range
        }
        return ranges
    }

    private fun extractPlaces(
        rawText: String,
        places: List<Place>,
        pickupIsHome: Boolean,
    ): Pair<FoundPlace?, FoundPlace?> {
        leavingFrom(normalizedText(rawText), places)?.let { return it }
        val stripped = stripCommandNoise(rawText)
        if (stripped.isEmpty()) return null to null
        val norm = normalizedText(stripped)
        val plain = norm.plain

        // "Tô no centro vou pro hospital": uma ligação clara só, e cada lado fica inteiro.
        // Primeiro na frase como ela veio: a limpeza do pedido tira o "quero ir" que liga os dois.
        for (said in listOf(normalizedText(rawText), norm)) {
            val route = spokenRoute(said.plain) ?: continue
            val p = parsePlaceCandidate(said.slice(route.pickup.first, route.pickup.last + 1), places)
            val d = parsePlaceCandidate(said.slice(route.dropoff.first, route.dropoff.last + 1), places)
            if (p != null && d != null) return p to d
        }

        // 1. "buscar em X e levar pra Y" / "to no X pro Y".
        EXPLICIT_PICKUP_AND_DEST.find(plain)?.let { m ->
            val pRange = m.groups[1]?.range
            val dRange = m.groups[2]?.range
            val p = pRange?.let { parsePlaceCandidate(norm.slice(it.first, it.last + 1), places) }
            val d = dRange?.let { parsePlaceCandidate(norm.slice(it.first, it.last + 1), places) }
            if (p != null || d != null) return p to d
        }

        // 2. "rua goias 120, e na verdade vou pra fazenda do seu ze" / "rua goias 120 centro pro hospital".
        STREET_THEN_DEST.find(plain)?.let { m ->
            val pRange = m.groups[1]?.range
            val dRange = m.groups[2]?.range
            val p = pRange?.let { parsePlaceCandidate(norm.slice(it.first, it.last + 1), places) }
            val d = dRange?.let { parsePlaceCandidate(norm.slice(it.first, it.last + 1), places) }
            if (d != null) return p to d
        }

        // 3. "de/do/da X para/pra/pro/ate Y" (forte) e depois "de/do/da X no/na Y" (como "do centro no santa rita").
        // O verbo de ir sai junto com o pedido; por isso é conferido na frase como ela veio.
        val goingFrom = EXPLICIT_GO_FROM.takeIf { GOING_FROM.containsMatchIn(normalizedText(rawText).plain) }
        for (regex in listOfNotNull(EXPLICIT_ORIGIN_DEST_STRONG, goingFrom, EXPLICIT_ORIGIN_DEST_SOFT)) {
            for (m in regex.findAll(plain)) {
                val pRange = m.groups[1]?.range ?: continue
                val dRange = m.groups[2]?.range ?: continue
                val rawFrom = norm.slice(pRange.first, pRange.last + 1)
                val rawTo = norm.slice(dRange.first, dRange.last + 1)
                // Evita falsos "de" dentro de "preciso de uma moto pro hospital" ou "rua das flores".
                if (looksLikeCommandBeforeOrigin(plain, m.range.first, rawFrom)) continue
                // "em fazenda do joao preciso...", "vou viajar uberlandia do centro pra rodoviaria": a roça e a cidade não podem sumir.
                val before = VIAJAR_E_PEDIR.replace(plain.substring(0, m.range.first), "")
                if (if (regex !== EXPLICIT_ORIGIN_DEST_SOFT) hidesOutside(before, places) else splitWords(before).any(::isRuralPlace)) continue
                val p = parsePlaceCandidate(rawFrom, places)
                if (regex === EXPLICIT_ORIGIN_DEST_SOFT && !isOrigin(plain.substring(0, pRange.first), rawFrom, p)) continue
                val d = parsePlaceCandidate(rawTo, places)
                // "No" e "na" só separam dois lugares da lista ("do centro na boa vista") ou com verbo de ir ("quero ir do mercado na boa vista").
                // Sem isso é um endereço só ("da rua das flores 10 no centro"), e ele fica inteiro como busca.
                if (regex === EXPLICIT_ORIGIN_DEST_SOFT && (p?.place == null || d?.place == null) && !GO_VERB.containsMatchIn(normalizedText(rawText).plain)) {
                    parsePlaceCandidate(norm.slice(pRange.first, dRange.last + 1), places)?.let { return it to null }
                    continue
                }
                if (p != null && d != null) return p to d
                // "do hospital pra casa": guarda a origem mesmo quando o destino "casa" ainda precisa de endereço.
                if (p != null && d == null && splitWords(rawTo) in listOf(listOf("casa"), listOf("minha", "casa"))) {
                    return p to null
                }
            }
        }

        bikeAt(normalizedText(rawText), places)?.let { return it }

        // 4. Origem explícita sem destino ("me busca na rua goias 120 centro", "to na frente da padaria do ze").
        if (!pickupIsHome) {
            EXPLICIT_PICKUP_ONLY.find(plain)?.let { m ->
                val pRange = m.groups[1]?.range
                if (pRange != null) {
                    val tailPlain = plain.substring(pRange.first, pRange.last + 1)
                    if (!FROM_TO_DEST_SEP.containsMatchIn(withoutAreaAtEnd(tailPlain, places))) {
                        val rawOrigin = norm.slice(pRange.first, pRange.last + 1)
                        val p = parsePlaceCandidate(rawOrigin, places)
                        if (p != null) return p to null
                    }
                }
            }
        }

        // 5. Sem certeza de origem: devolve só dropoff se houver "para/pra/pro/ir no/ate".
        for (m in DEST_ONLY_REGEX.findAll(plain)) {
            val dRange = m.groups[1]?.range ?: continue
            // "boa vista saindo agora": o que vem depois de "saindo" não é o destino.
            val end = LEAVING.find(plain.substring(dRange.first, dRange.last + 1))?.let { dRange.first + it.range.first }
                ?.takeUnless { hidesOutside(plain.substring(it, dRange.last + 1), places) } ?: (dRange.last + 1)
            val rawDest = norm.slice(dRange.first, end)
            val d = parsePlaceCandidate(rawDest, places)
            if (d != null) return null to d
        }

        return null to null
    }

    /**
     * "do centro na boa vista" diz de onde a pessoa sai; em "patos de minas no centro", "fazenda do joão na boa vista" e
     * "farmácia do centro na boa vista" o "de" é do nome do lugar. Vale como origem o lugar da lista, a rua ou o bairro dito;
     * nome solto, só no começo ou depois de palavra de pedido.
     */
    private fun isOrigin(before: String, rawFrom: String, from: FoundPlace?): Boolean {
        val from3 = splitWords(rawFrom)
        val words = splitWords(before)
        val said = words.dropLast(1)
        if (said.isEmpty()) return true
        if ((1..minOf(4, said.size)).any { Municipios.perto((said.takeLast(it) + words.last() + from3).joinToString(" "), null) }) return false
        // "uberlândia perto da rodoviária no centro", "uberlândia saindo do hospital no centro": o que veio antes é parte do destino.
        if (startsWithPlaceName(said.last()) || said.any(::isRuralPlace) || endsInReference(said) || namesCity(before)) return false
        val clear = from?.place != null || from3.firstOrNull() in STREET_TYPES || areaSaidIn(rawFrom, "") != null
        return clear || said.last() in BEFORE_ORIGIN
    }

    /** "Em frente a prefeitura do hospital no centro": sem um novo pedido depois da referência, ela é o destino. */
    private fun endsInReference(said: List<String>): Boolean {
        val at = said.indexOfLast { it in REFERENCES }
        return at >= 0 && said.drop(at + 1).none(ASKING_WORDS::contains)
    }

    /** Cidade em qualquer ponto do trecho. "Sou a mariana" e "leva a aparecida" são gente; "vou pra mariana" é viagem. */
    private fun namesCity(before: String): Boolean {
        val words = splitWords(before)
        return words.indices.any { start ->
            (1..minOf(5, words.size - start)).any { size ->
                val name = words.subList(start, start + size)
                val isPerson = name.all(PERSON_NAMES::contains) && PERSON_BEFORE.containsMatchIn(words.take(start).joinToString(" "))
                !isPerson && (name.singleOrNull() in CITY_NICKNAMES || (name.none(BEFORE_ORIGIN::contains) && Municipios.pertoComErro(name.joinToString(" "), null)))
            }
        }
    }

    /** Trecho que um atalho jogaria fora: com cidade, roça ou viagem, o atalho não vale e a conversa pergunta. */
    private fun hidesOutside(discarded: String, places: List<Place>): Boolean {
        val words = splitWords(discarded)
        if (words.any { isRuralPlace(it) || it in OUTSIDE_WORDS } || OUTSIDE_PHRASE.containsMatchIn(words.joinToString(" "))) return true
        // "Santa Rita de Minas" é cidade mesmo com "Santa Rita" cadastrada.
        if ((3..5).any { size -> words.windowed(size).any { Municipios.perto(it.joinToString(" "), null) } }) return true
        // Lugar cadastrado pela base não é cidade de fora, mesmo com nome parecido.
        val listed = places.filterNot { it.archived }.map { splitWords(it.name).joinToString(" ") }.filter { it.isNotEmpty() }.sortedByDescending { it.length }
        return namesCity(listed.fold(" " + words.joinToString(" ") + " ") { rest, name -> rest.replace(" $name ", " , ") })
    }

    private fun leavingFrom(norm: NormalizedText, places: List<Place>): Pair<FoundPlace?, FoundPlace?>? {
        val leaving = THEN_LEAVING_FROM.find(norm.plain) ?: return null
        val said = norm.plain.substring(0, leaving.range.first)
        val origin = leaving.groups[1]!!.range
        if (!GOING_TO.containsMatchIn(said) || THEN_TO.containsMatchIn(leaving.groupValues[1])) return null
        val to = DEST_ONLY_REGEX.find(said)?.groups?.get(1)?.range ?: return null
        // Dois destinos ou um "não quero ir" antes: não dá para saber qual vale.
        if (DEST_WORD.findAll(said).count() != 1 || NO_WORD.containsMatchIn(said) || hidesOutside(said.substring(0, to.first), places)) return null
        val dropoff = parsePlaceCandidate(norm.slice(to.first, to.last + 1), places) ?: return null
        // Com parada no caminho, o destino continua o que foi dito e a busca é perguntada.
        if (STOP_ON_THE_WAY.containsMatchIn(leaving.groupValues[1])) return if (hidesOutside(leaving.groupValues[1], places)) null else null to dropoff
        val pickup = parsePlaceCandidate(norm.slice(origin.first, origin.last + 1), places)?.takeIf(::isClearPlace) ?: return null
        return pickup to dropoff
    }

    private fun bikeAt(norm: NormalizedText, places: List<Place>): Pair<FoundPlace?, FoundPlace?>? {
        val asked = BIKE_AT.find(norm.plain) ?: return null
        val said = norm.plain.substring(0, asked.range.first)
        if (NO_WORD.containsMatchIn(said) || hidesOutside(said, places)) return null
        val at = asked.groups[1]!!.range
        val to = THEN_TO.find(norm.plain, at.first)
        // "de frente pro hospital" é referência da busca; "rua pará" não é "para".
        val beforeTo = to?.let { splitWords(norm.plain.substring(at.first, it.range.first)).lastOrNull() }
        if (beforeTo in REFERENCE_WORDS || beforeTo in STREET_TYPES) return null
        val pickup = parsePlaceCandidate(norm.slice(at.first, to?.range?.first ?: (at.last + 1)), places)?.takeIf { isClearPlace(it) || namesCity(it.text) } ?: return null
        // "Quero uma moto no centro", sem destino, pode ser a busca ou o destino: continua perguntando.
        if (to == null && pickup.place?.name.equals(pickup.text, ignoreCase = true)) return null
        return pickup to to?.let { parsePlaceCandidate(norm.slice(it.range.last + 1, at.last + 1), places) }
    }

    /** Lugar da lista, rua, bairro dito ou estabelecimento. "No momento", "na hora" e "em dinheiro" não são. */
    internal fun isClearPlace(found: FoundPlace): Boolean =
        found.place != null || splitWords(found.text).firstOrNull() in STREET_TYPES || startsWithPlaceName(found.text) || areaSaidIn(found.text, "") != null ||
            splitWords(found.text).any(::isRuralPlace)

    /** "Tô na rua B 10, no Centro": vírgula e bairro da lista no fim é o bairro da própria busca, e não outro lugar. */
    private fun withoutAreaAtEnd(said: String, places: List<Place>): String {
        val names = places.filterNot { it.archived }.map { splitWords(it.name).joinToString(" ") }.filter { it.isNotEmpty() }
        if (names.isEmpty()) return said
        return Regex(",\\s*(?:no|na)\\s+(?:bairro\\s+)?(?:${names.joinToString("|", transform = Regex::escape)})\\W*$").replace(said, "")
    }

    private fun looksLikeCommandBeforeOrigin(plain: String, matchStart: Int, rawFrom: String): Boolean {
        val fromWords = splitWords(rawFrom)
        if (fromWords.isEmpty()) return true
        if (fromWords.first() in setOf("uma", "um", "duas", "dois", "moto", "motos", "mototaxi", "corrida", "encomenda")) {
            return true
        }
        val before = splitWords(plain.substring(0, matchStart)).lastOrNull()
        return before in STREET_TYPES
    }

    private fun stripCommandNoise(rawText: String): String {
        val norm = normalizedText(rawText)
        val bikeRanges = CLEAN_BIKE_PHRASE.findAll(norm.plain).map { it.range }.toList()
        var current = norm.removeRanges(bikeRanges)
        // Limpa o verbo/pedido do começo sem perder os acentos do restante do endereço.
        repeat(2) {
            val n = normalizedText(current)
            val lead = CLEAN_LEADING_COMMAND.find(n.plain) ?: return@repeat
            current = n.removeRanges(listOf(lead.range))
        }
        return collapseSpaces(current)
    }

    private fun parsePlaceCandidate(raw: String, places: List<Place>): FoundPlace? {
        var text = EDGE_PUNCT.replace(raw, "").trim()
        if (text.isEmpty()) return null

        val normLead = normalizedText(text)
        CLEAN_LEADING_FILLERS.find(normLead.plain)?.let { m ->
            text = EDGE_PUNCT.replace(normLead.removeRanges(listOf(m.range)), "").trim()
        }
        val normTrail = normalizedText(text)
        CLEAN_TRAILING_FILLERS.find(normTrail.plain)?.let { m ->
            text = EDGE_PUNCT.replace(normTrail.removeRanges(listOf(m.range)), "").trim()
        }
        if (text.isEmpty() || isClearYes(text) || isSmallTalk(text)) return null

        val tokens = splitWords(text)
        if (tokens.isEmpty()) return null
        if (tokens.all { it.all(Char::isDigit) }) return null
        if (tokens.sumOf { it.count(Char::isLetter) } < 2) return null
        if (tokens.size == 1 && tokens[0] in NON_PLACE_SINGLE_WORDS) return null
        if (tokens.first() in NON_PLACE_STARTS) return null

        // Artigo solto antes do lugar ("a rodoviária", "o hospital") sai; "na frente da..." fica.
        val cleaned = if (tokens.size >= 2 && tokens[0] in setOf("o", "a", "os", "as")) {
            val n = normalizedText(text)
            val firstWordEnd = wordSpans(n.plain).first().end
            text.substring(firstWordEnd).trim()
        } else {
            text
        }
        if (cleaned.isEmpty()) return null
        val found = address(cleaned, places)
        return found.takeIf { it.text.isNotEmpty() }
    }

    private fun stripAuxForAddress(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val norm = normalizedText(trimmed)
        val ranges = buildList {
            extractChange(norm)?.second?.let(::add)
            addAll(extractRoundTrip(norm))
        }
        var result = if (ranges.isEmpty()) trimmed else norm.removeRanges(ranges)
        result = EDGE_PUNCT.replace(result, "").trim()
        result = LOCATION_PREFIX_VERB.replace(result, "").trim()
        result = collapseSpaces(result)
        return if (result.isEmpty()) collapseSpaces(EDGE_PUNCT.replace(trimmed, "")) else result
    }

    private fun findStreetNumberIndex(spans: List<WordSpan>): Int? {
        if (spans.size < 2) return null
        val skip = HashSet<Int>()
        for (i in spans.indices) {
            val w = spans[i].plain
            if (w in COMPLEMENT_LABELS && i + 1 < spans.size && isHouseNumberToken(spans[i + 1].plain)) {
                skip += i + 1
            }
            if (isHouseNumberToken(w) && i + 2 < spans.size && spans[i + 1].plain == "de" && spans[i + 2].plain in MONTHS) {
                skip += i
            }
        }
        // Marcador explícito ("n 120", "nº 120", "numero 120").
        for (i in 0 until spans.lastIndex) {
            if (spans[i].plain in STREET_NUMBER_LABELS || spans[i].raw.lowercase(Locale.ROOT) in STREET_NUMBER_LABELS) {
                val next = spans[i + 1].plain
                if (isHouseNumberToken(next) || next == "sn") return i + 1
            }
        }
        // "s/n" separado em dois spans "s" e "n".
        for (i in 1 until spans.lastIndex) {
            if (spans[i].plain == "s" && spans[i + 1].plain == "n") return i + 1
            if (spans[i].plain == "sn") return i
        }

        val candidates = (1 until spans.size).filter { i ->
            i !in skip && isHouseNumberToken(spans[i].plain)
        }
        if (candidates.isEmpty()) return null
        // Em "rua 4, 90", o "4" é o nome da rua e o "90" é o número da casa.
        if (candidates.size >= 2 && candidates[0] == 1 && spans[0].plain in STREET_TYPES) {
            return candidates[1]
        }
        return candidates.first()
    }

    private fun isHouseNumberToken(token: String): Boolean {
        if (token.isEmpty() || !token[0].isDigit()) return false
        val digits = token.takeWhile(Char::isDigit)
        val suffix = token.drop(digits.length)
        return digits.length in 1..5 && (suffix.isEmpty() || (suffix.length == 1 && suffix[0].isLetter()))
    }

    private fun findTailPlace(
        cleaned: String,
        spans: List<WordSpan>,
        numIdx: Int?,
        places: List<Place>,
    ): Pair<IntRange, Place>? {
        val active = places.filterNot { it.archived }
        if (active.isEmpty()) return null

        // "Em frente ao hospital", sem rua nem número: a pessoa está ali, então o preço é o de lá.
        val atTheDoor = if (numIdx == null) spans.take(2).indexOfFirst { it.plain == "frente" } else -1
        val searchFrom = when {
            atTheDoor >= 0 -> atTheDoor + 1
            // Regra dura: quando há número da rua, o lugar SÓ pode vir depois dele ("rua rodoviaria 10" = sem lugar).
            numIdx != null -> numIdx + 1
            spans[0].plain in STREET_TYPES -> findSeparatorAfterStreet(cleaned, spans) ?: return null
            else -> 0
        }
        val reference = (searchFrom until spans.size).firstOrNull { spans[it].plain in REFERENCE_WORDS }
            ?: return findPlaceBetween(cleaned, spans, searchFrom, spans.size, numIdx, active)
        findPlaceBetween(cleaned, spans, searchFrom, reference, numIdx, active)?.let { return it }
        // "Rua X 10, perto do hospital, centro": depois da vírgula que fecha a referência, o bairro volta a valer.
        val afterReference = (reference + 1 until spans.size).firstOrNull { ',' in cleaned.substring(spans[it - 1].end, spans[it].start) }
            ?: return null
        if ((afterReference until spans.size).any { spans[it].plain in REFERENCE_WORDS }) return null
        return findPlaceBetween(cleaned, spans, afterReference, spans.size, numIdx, active)
    }

    private fun findPlaceBetween(
        cleaned: String,
        spans: List<WordSpan>,
        searchFrom: Int,
        limit: Int,
        numIdx: Int?,
        active: List<Place>,
    ): Pair<IntRange, Place>? {
        if (searchFrom >= limit) return null

        val maxPlaceTokens = active.maxOf { splitWords(it.name).size }.coerceAtLeast(1) + 1

        for (end in limit downTo searchFrom + 1) {
            if (end < spans.size) {
                val between = cleaned.substring(spans[end - 1].end, spans[end].start)
                val hasPunct = between.any { it in ",;-./" }
                if (!hasPunct && spans[end].plain !in AFTER_PLACE_WORDS) continue
            }
            val minStart = maxOf(searchFrom, end - maxPlaceTokens)
            for (start in minStart until end) {
                if (spans[start].plain in PLACE_PREPOSITIONS) continue
                if (numIdx == null && !canStartPlace(cleaned, spans, start)) continue
                val slice = cleaned.substring(spans[start].start, spans[end - 1].end)
                when (val match = PlaceSearch.find(slice, active)) {
                    is PlaceSearch.Match.One -> return (start until end) to match.place
                    is PlaceSearch.Match.Doubt -> return null
                    is PlaceSearch.Match.None -> Unit
                }
            }
        }
        return null
    }

    /** Sem número na frase, "mercado santa rita" e "padaria da rua santa rita" não dizem o bairro. */
    private fun canStartPlace(cleaned: String, spans: List<WordSpan>, start: Int): Boolean {
        if (start == 0) return true
        if (cleaned.substring(spans[start - 1].end, spans[start].start).any { it in ",;-./" }) return true
        if (spans[start - 1].plain in setOf("bairro", "setor")) return true
        if (spans[start - 1].plain !in PLACE_PREPOSITIONS) return false
        return start < 2 || spans[start - 2].plain !in STREET_TYPES
    }

    private fun findSeparatorAfterStreet(cleaned: String, spans: List<WordSpan>): Int? {
        for (i in 1 until spans.size) {
            val between = cleaned.substring(spans[i - 1].end, spans[i].start)
            if (between.any { it in ",-;/" }) return i
            if (spans[i].plain in setOf("bairro", "setor", "no", "na") && i + 1 < spans.size) return i + 1
        }
        return null
    }

    private fun formatWords(
        cleaned: String,
        numIdx: Int?,
        placeMatch: Pair<IntRange, Place>?,
    ): String {
        val spans = wordSpans(cleaned)
        if (spans.isEmpty()) return ""

        val numberCommaAt = when {
            numIdx == null -> -1
            numIdx >= 2 && (spans[numIdx - 1].plain in STREET_NUMBER_LABELS ||
                spans[numIdx - 1].raw.lowercase(Locale.ROOT) in STREET_NUMBER_LABELS) -> numIdx - 1
            numIdx >= 2 && spans[numIdx - 1].plain == "s" && spans[numIdx].plain == "n" -> numIdx - 1
            else -> numIdx
        }

        val placeRange = placeMatch?.first
        val out = StringBuilder(cleaned.length + 8)
        var i = 0
        var firstOut = true

        while (i < spans.size) {
            val isPlaceStart = placeRange != null && i == placeRange.first
            val prevSpan = if (i > 0) spans[i - 1] else null
            val between = if (prevSpan != null) cleaned.substring(prevSpan.end, spans[i].start) else ""
            val isDashSeparator = " - " in between || between.startsWith(" -") || between.endsWith("- ")
            val isClausePunct = between.any { it in ",;" } || isDashSeparator

            if (!firstOut) {
                val forceComma = when {
                    i == numberCommaAt && i > 0 -> true
                    isPlaceStart && prevSpan != null && prevSpan.plain !in PLACE_PREPOSITIONS -> true
                    placeRange != null && i == placeRange.last + 1 -> true
                    isClausePunct -> true
                    else -> false
                }
                val keepSlash = between.trim() == "/"
                val keepHyphen = between == "-"
                val keepDot = between.startsWith(".")
                when {
                    keepSlash -> out.append('/')
                    keepHyphen -> out.append('-')
                    forceComma -> {
                        if (keepDot) out.append('.')
                        out.append(", ")
                    }
                    keepDot -> out.append(". ")
                    else -> out.append(' ')
                }
            }

            if (isPlaceStart && placeMatch != null) {
                out.append(placeMatch.second.name)
                i = placeMatch.first.last + 1
            } else {
                val raw = spans[i].raw
                val plain = spans[i].plain
                val keepLower = !firstOut && plain in LOWERCASE_TITLE_WORDS && !isClausePunct && i != numberCommaAt
                val isLabelN = i == numberCommaAt &&
                    (plain in STREET_NUMBER_LABELS || raw.lowercase(Locale.ROOT) in STREET_NUMBER_LABELS)
                out.append(
                    when {
                        isLabelN -> raw.lowercase(Locale.ROOT)
                        keepLower -> raw.lowercase(Locale.ROOT)
                        else -> capitalizeWord(raw)
                    },
                )
                i++
            }
            firstOut = false
        }
        return out.toString()
    }

    private fun capitalizeWord(raw: String): String {
        val lower = raw.lowercase(Locale.ROOT)
        if (lower.isEmpty() || !lower[0].isLetter()) return lower
        return lower[0].uppercaseChar() + lower.substring(1)
    }

    private fun parseCentsPart(frac: String): Long? = when (frac.length) {
        0 -> 0L
        1 -> frac.toLongOrNull()?.let { it * 10L }
        2 -> frac.toLongOrNull()
        else -> null
    }

    private fun validMoneyCents(reais: Long, cents: Long): Long? {
        val total = reais * 100L + cents
        return total.takeIf { it in 1L..MAX_MONEY_CENTS }
    }

    private inline fun <T, R : Any> List<T>.lastNotNullOfOrNull(transform: (T) -> R?): R? {
        for (i in lastIndex downTo 0) {
            transform(this[i])?.let { return it }
        }
        return null
    }
}
