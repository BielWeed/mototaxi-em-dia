package com.barberflow.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.barberflow.app.LocalDataTransfer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Instalar por cima do APK de teste 0.1.0 (banco 1) não pode perder nada nem inventar preço. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class NormalPriceMigrationTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val name = "preco-normal-migracao.db"

    private fun schema(version: Int): JSONObject {
        val path = "schemas/com.barberflow.app.data.AppDatabase/$version.json"
        return JSONObject(listOf(File(path), File("android-app/$path")).first { it.isFile }.readText()).getJSONObject("database")
    }

    private fun createVersion1() {
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            val database = schema(1)
            val entities = database.getJSONArray("entities")
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val table = entity.getString("tableName")
                old.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) old.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
            val setup = database.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) old.execSQL(setup.getString(i))
            old.execSQL("INSERT INTO base_settings VALUES(1,'Base Antiga','Monte Carmelo, MG',1,1,0,'DESTINATION',300,1320,360,2500,20,77)")
            old.execSQL("INSERT INTO places(id,name,priceCents,archived) VALUES('centro','Centro',800,0)")
            old.version = 1
        }
    }

    @Test
    fun `banco 1 atualiza sem perder nada e comeca sem preco normal`() = runBlocking {
        createVersion1()
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name).addMigrations(MIGRATION_1_2).build()
        try {
            val settings = requireNotNull(db.base().settings())
            assertEquals(2, db.openHelper.readableDatabase.version)
            assertEquals("Base Antiga", settings.name)
            assertEquals("DESTINATION", settings.priceRule)
            assertEquals(300L, settings.nightExtraCents)
            assertEquals(2500L, settings.dailyFeeCents)
            assertEquals(77, settings.nextRideNumber)
            assertEquals(0L, settings.normalPriceCents)

            db.base().saveSettings(settings.copy(normalPriceCents = 900L))
            val transfer = LocalDataTransfer(db)
            val backup = transfer.exportJson()
            transfer.restoreJson(backup)
            assertEquals(900L, db.base().settings()?.normalPriceCents)

            // Cópia feita no aplicativo anterior, que não conhecia o campo.
            val old = JSONObject(backup)
            old.getJSONObject("tables").getJSONArray("base_settings").getJSONObject(0).remove("normalPriceCents")
            transfer.restoreJson(old.toString())
            assertEquals(0L, db.base().settings()?.normalPriceCents)
            assertEquals("Base Antiga", db.base().settings()?.name)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
