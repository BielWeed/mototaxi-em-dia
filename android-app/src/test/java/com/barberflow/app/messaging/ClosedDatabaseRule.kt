package com.barberflow.app.messaging

import com.barberflow.app.data.AppDatabase
import org.junit.rules.ExternalResource

/**
 * O serviço sem banco emprestado abre o do app, que é único por processo. Cada teste do Robolectric descarta os bancos do
 * anterior, então o que sobrou aberto não serve mais e o ouvinte nem chegaria a conectar.
 */
class ClosedDatabaseRule : ExternalResource() {
    override fun before() = AppDatabase.resetForTest()
    override fun after() = AppDatabase.resetForTest()
}
