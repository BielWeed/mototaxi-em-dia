package com.mototaxiemdia.core

/** Quem responde "1" a toda pergunta "Bairro X, certo?". A pergunta em si é conferida em [AreaConfirmTest]. */
internal class SayingYes {
    private val talk = RideTalk()

    fun handle(state: TalkState, input: TalkInput, ctx: TalkContext): TalkTurn {
        var turn = talk.handle(state, input, ctx)
        repeat(2) { if (turn.state.step == TalkStep.CONFIRM_AREA) turn = talk.handle(turn.state, TalkInput("1"), ctx) }
        return turn
    }

    fun afterCreate(turn: TalkTurn, result: CreateResult, ctx: TalkContext) = talk.afterCreate(turn, result, ctx)
}
