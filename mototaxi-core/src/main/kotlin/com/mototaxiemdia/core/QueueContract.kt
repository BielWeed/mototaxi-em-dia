package com.mototaxiemdia.core

/** Retrato que toda regra da fila recebe e devolve. O banco lê tudo, chama a regra e grava, na MESMA transação. */
data class BaseSnapshot(val rides: List<Ride>, val drivers: List<Driver>)

/** O que a tela mostra depois do toque, e o que o "Desfazer" restaura. */
data class UndoStep(
    val message: String,
    /** Como estavam as corridas e os motoqueiros tocados, ANTES. */
    val ridesBefore: List<Ride>,
    val driversBefore: List<Driver>,
    /** Como ficaram, DEPOIS: se algum mudou desde então, desfazer é recusado. */
    val ridesAfter: List<Ride>,
    val driversAfter: List<Driver>,
)

sealed interface QueueResult {
    data class Ok(val snapshot: BaseSnapshot, val undo: UndoStep?) : QueueResult
    /** Nada mudou, e não é erro: segundo toque do mesmo botão. */
    data object AlreadyDone : QueueResult
    /** Nada mudou: [message] explica à secretária, em português simples. */
    data class Refused(val message: String) : QueueResult
}
