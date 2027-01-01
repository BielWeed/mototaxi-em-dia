package com.mototaxiemdia.core

/*
 * "Vou sozinha", "tem desconto?", "a rua é de terra": conversa que não diz lugar nenhum. Com o resumo na tela, vai na observação e o valor fica.
 * A regra é ao contrário da trava: só passa a frase em que TODAS as palavras são conhecidas e nenhuma pode ser outro endereço ou correção.
 * Palavra que não está aqui deixa o valor com a atendente. Esta lista só encurta conversa: esquecer uma palavra nunca dá preço errado.
 */
/** Nunca aparecem em nome de bairro (conferido com os 10.041 nomes do Censo 2022 do IBGE): a frase precisa de pelo menos uma. */
private val ONLY_TALK = setOf(
    "acabando", "acabou", "aguenta", "ainda", "alguem", "amiga", "amigo", "anda", "andando", "andar", "assim", "atrasada", "atrasado", "atraso",
    "audio", "avo", "balde", "baratinho", "barato", "bastante", "bateria", "bebe", "bege", "bermuda", "blusa", "bolo", "bolsa", "bolsinha", "bota",
    "bravo", "buraco", "buracos", "cabe", "cabem", "cachorra", "cachorro", "cachorros", "cadeado", "cadeira", "cadeirante", "calca", "calor",
    "camisa", "camiseta", "campainha", "cansada", "cansado", "capa", "capacete", "capacetes", "carregando", "carregar", "casaco", "celular",
    "chave", "chinelo", "chovendo", "chover", "chuva", "cinza", "cobram", "colo", "coluna", "consigo", "corre", "correndo", "criancas",
    "cuidado", "cunhada", "cunhado", "dela", "dele", "demais", "desconto", "desculpa", "devagar", "devagarinho", "digitando", "digitar", "documento",
    "documentos", "doente", "dor", "dormindo", "educado", "encomenda", "entendi", "entendo", "envelope", "escrevendo", "escrever",
    "esperar", "esperei", "esposa", "esposo", "esqueci", "estava", "faz", "febre", "fiado", "ficar", "ficou", "filha", "foi", "fragil", "frio",
    "funciona", "garagem", "garoa", "garrafa", "garupa", "gata", "gatinho", "gato", "gesso", "grade", "gravida", "hj", "idosa", "idoso", "interfone",
    "internet", "irmao", "ja", "janela", "jaqueta", "joelho", "lama", "late", "latindo", "lembro", "leve", "malas", "mandei", "mao", "marido",
    "marmita", "marrom", "medo", "menina", "mensagem", "meu", "meus", "minha", "minhas", "mochila", "moedas", "molhada", "molhado", "molhar",
    "morde", "motoqueira", "muleta", "nada", "namorada", "namorado", "nem", "neta", "ninguem", "nunca", "oculos", "ontem", "ouco", "ouvido", "ouvir",
    "pacote", "pacotes", "paga", "pagando", "paguei", "panela", "peco", "pedi", "perna", "pesada", "pesado", "poeira", "posso", "precisar", "presa",
    "preso", "pressinha", "prima", "promocao", "q", "qd", "rapidinho", "repete", "robo", "roupa", "roxa", "roxo", "sacola", "sacolas", "se",
    "segura", "segurando", "segurar", "semana", "sempre", "sera", "simpatico", "so", "sobrinha", "sogra", "sogro", "solta", "solto",
    "sozinha", "sozinho", "subida", "tambem", "tava", "taxa", "telefone", "tenis", "tia", "tio", "tirando", "trazendo", "trocado", "trouxe",
    "uniforme", "usar", "uso", "vai", "varanda", "vem", "vestido", "vidro", "viseira", "vou", "zap",
)

/** Também aparecem em nome de bairro ("Morro Azul", "Barro Preto"): sozinhas não bastam. */
private val ALSO_IN_NAMES = setOf(
    "alta", "alto", "amarela", "amarelo", "amor", "arvore", "asfalto", "azul", "baixa", "baixo", "barro", "bau", "bone", "braco", "branca", "branco",
    "brava", "caixa", "caixas", "calcada", "chaves", "crianca", "deus", "era", "escada", "escura", "escuro", "eu", "ferro", "filho", "graca",
    "gracas", "grande", "irma", "ladeira", "laranja", "mae", "mala", "mansa", "manso", "meio", "menino", "moca", "moeda", "morro", "muro", "nenem",
    "neto", "paciencia", "pai", "pe", "pelo", "pequena", "pequeno", "porta", "portao", "poste", "pq", "prata", "preta", "preto", "primeira", "primo",
    "quente", "remedio", "remedios", "rosa", "saco", "saia", "senhor", "senhora", "seu", "sinal", "sobrinho", "sol", "sua", "tempo", "terra",
    "vento", "verde", "vermelha", "vermelho",
)

private val SMALL_TALK_WORDS = ONLY_TALK + ALSO_IN_NAMES

/** Depois de "no", "na", "em" ou "pra", o que não é lugar: "no colo", "na chuva", "pra mim". */
private val NOT_A_PLACE_AFTER = setOf(
    "colo", "mao", "maos", "garupa", "chuva", "sol", "frio", "celular", "telefone", "zap", "pix", "cartao", "dinheiro", "debito", "credito", "bolsa", "bolsinha", "mochila",
    "sacola", "caixa", "bau", "porta", "portao", "calcada", "garagem", "escada", "varanda", "pe", "braco", "perna", "joelho", "coluna", "capacete", "hora", "pressa",
    "mim", "ele", "ela", "eu", "motoqueiro", "motoqueira", "agora", "ja", "hoje", "moto", "pagar", "ir", "andar", "esperar", "segurar", "carregar", "caber", "ver", "ajudar", "chegar", "ser", "ficar", "usar",
)
private val LINKS = setOf("na", "no", "nas", "nos", "em", "num", "numa", "pra", "pro", "para", "ate", "ao", "aos")
private fun linksAPlace(words: List<String>): Boolean = words.withIndex().any { (i, word) ->
    word in LINKS && words.drop(i + 1).firstOrNull { it !in setOf("a", "o", "as", "os", "minha", "meu", "sua", "seu") } !in NOT_A_PLACE_AFTER
}

/** Com uma destas, a pessoa pode estar trocando o endereço, somando uma parada ou falando de outra viagem. */
private val MAY_CHANGE = setOf(
    "outra", "outro", "muda", "mudar", "troca", "trocar", "destino", "lugar", "la", "ali", "ca", "antes", "depois", "passa", "passar", "passo", "passe", "passando",
    "paro", "pare", "parar", "parando", "busca", "buscar", "busque", "leva", "levar", "leve", "levando", "deixa", "deixar", "deixe", "deixando", "pega", "pegar", "pegue",
    "entrega", "entregar", "entregue", "viagem", "saindo", "sair", "saio", "partindo", "bairro", "numero", "volta", "voltar",
)

/** "Quero mandar uma encomenda", "marcar outra corrida": é pedido, e não conversa. */
private val ORDERS = setOf("manda", "mandar", "mande", "enviar", "marcar", "agendar", "pedir", "corrida", "encomenda")

private const val PEOPLE = "(?:mae|pai|filha|filho|irma|irmao|esposa|esposo|marido|tia|tio|avo|sobrinha|sobrinho|prima|primo|sogra|sogro|cunhada|cunhado|neta|neto|namorada|namorado|amiga|amigo|senhora|senhor|moca)"
/** "Na minha tia", "pra minha mãe", "da minha sogra": a casa de alguém é um lugar. "Com minha mãe" não. */
private val AT_SOMEONES = Regex("\\b(?:na|no|nas|nos|em|pra|pro|para|ate|da|do|de) (?:(?:a|o|minha|meu|sua|seu) )*$PEOPLE\\b")
/** "A rua é de terra", "a casa é amarela": descreve o que já está no pedido. Sozinhas, "rua" e "casa" são começo de endereço ("Casa Amarela" é bairro). */
private const val COLORS = "(?:azul|preto|preta|branco|branca|vermelho|vermelha|verde|amarelo|amarela|rosa|cinza|marrom|bege)"
private val DESCRIBES = Regex(
    "^(?:(?:(?:a|minha|aqui) )*rua (?:aqui )?(?:e|eh|ta|esta) (?:(?:toda|muito) )*(?=(?:de|com|cheia de) (?:terra|barro|buraco|buracos|poeira|lama|asfalto)\\b|escura$)" +
        "|(?:(?:a|minha) )*casa (?:e|eh) (?=$COLORS\\b)|(?:(?:o|meu|e|eh|tem|um) )*portao (?:(?:de ferro|e|eh|grande|pequeno) )*(?=$COLORS$))",
)
private val HOW_MANY = Regex("\\b(?:(?:so|sao|somos) )*(?:\\d|um|uma|dois|duas|tres|quatro) (?:motos?|mototaxis?|pessoas?)\\b")

/** "Minha mãe vai comigo", "tem um idoso comigo": vai mais alguém e ninguém disse quantas motos. Cada moto leva uma pessoa: o valor de uma só estaria errado. */
private val COMPANY = Regex(
    "\\b(?:comigo|junto|acompanhad[ao])\\b|\\bvamos\\b|" +
        "\\b(?:$PEOPLE|crianca|criancas|menino|menina|idoso|idosa|cadeirante|alguem)\\b.*\\b(?:vai|vem|vou)\\b|\\b(?:vai|vem|vou|somos)\\b.*\\b(?:$PEOPLE|crianca|criancas|menino|menina|idoso|idosa|cadeirante|alguem)\\b",
)
private fun bringsSomeone(words: List<String>): Boolean {
    val said = words.joinToString(" ")
    return "pagar" !in words && "paga" !in words && "colo" !in words && COMPANY.containsMatchIn(said) && RideUnderstanding.bikes(said) == null
}

private fun onlySmallTalk(words: List<String>, ctx: TalkContext): Boolean {
    val said = words.joinToString(" ")
    return !bringsSomeone(words) && words.none { it in MAY_CHANGE } && words.all { it in SMALL_TALK_WORDS || saysNoPlace(it) } && !AT_SOMEONES.containsMatchIn(said) && !linksAPlace(words) &&
        ctx.places.none { isInside(it.name, said) }
}

/** A mensagem inteira é conversa que não fala de lugar. */
internal fun isSmallRemark(text: String, ctx: TalkContext): Boolean {
    val plain = splitWords(text).joinToString(" ")
    val describes = DESCRIBES.containsMatchIn(plain)
    val words = splitWords(DESCRIBES.replace(plain, "")).filterNot { isLaughOnly(it) }
    // Só com palavras que a conferência já ignorava ("já vou", "não"), tudo segue como era.
    return words.none { it in ORDERS } && (describes || words.any { it in ONLY_TALK && !saysNoPlace(it) }) && onlySmallTalk(words, ctx)
}

/** Agradecimento e pressa que só fazem sentido depois do "sim": "certinho, valeu demais", "sim, corre que tô atrasado". */
private val AFTER_YES = setOf(
    "manda", "mandar", "traz", "trazer", "rapido", "voando", "acelera", "logo", "valeu", "vlw", "brigado", "brigada", "brigadao", "obrigado", "obrigada", "obg", "viu",
    "acertou", "acertei", "entendeu", "finalmente", "enfim", "querido", "querida", "chefe", "patrao", "abencoe", "precisa", "preciso", "uai", "pfv", "pf", "favor", "agora", "hoje", "sim",
)

private val NOT_SURE = setOf("nao", "n", "nn", "num", "mas", "mais", "porem", "ou", "acho", "sera", "talvez", "sei", "certeza", "duvida", "nem", "so", "quase", "quando", "se")

/** O que veio depois do "sim": "kkk", "obrigada", "tô com pressa", "2 motos". Com dúvida, outro lugar ou palavra desconhecida, não é só o sim. */
internal fun isJustChatAfterYes(rest: String, ctx: TalkContext): Boolean {
    val all = splitWords(HOW_MANY.replace(splitWords(stripChangeClause(rest)).joinToString(" "), " ")).filterNot { isLaughOnly(it) }
    val words = all.filterNot { it in AFTER_YES }
    // "Sim, azul" e "sim, barro branco" podem ser outro bairro.
    return all.none { it in NOT_SURE } && onlySmallTalk(words, ctx) && (words.all { saysNoPlace(it) } || words.any { it in ONLY_TALK })
}
