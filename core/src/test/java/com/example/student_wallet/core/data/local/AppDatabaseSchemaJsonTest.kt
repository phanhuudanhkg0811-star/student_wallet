package com.example.student_wallet.core.data.local

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppDatabaseSchemaJsonTest {

    private fun readSchemaJson(version: Int): JSONObject {
        val relativePath = "schemas/com.example.student_wallet.core.data.local.AppDatabase/$version.json"
        val file = listOf(File(relativePath), File("core/$relativePath"))
            .firstOrNull(File::exists)
        requireNotNull(file) { "Missing Room schema file for version $version ($relativePath)" }
        return JSONObject(file.readText(Charsets.UTF_8))
    }

    private fun entitiesByTableName(schema: JSONObject): Map<String, JSONObject> {
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        return buildMap {
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                put(entity.getString("tableName"), entity)
            }
        }
    }

    private fun columnSignatures(entity: JSONObject): List<String> {
        val fields = entity.getJSONArray("fields")
        return buildList {
            for (i in 0 until fields.length()) {
                val field = fields.getJSONObject(i)
                add(
                    listOf(
                        field.getString("columnName"),
                        field.getString("affinity"),
                        field.optBoolean("notNull", false).toString(),
                        field.optString("defaultValue", "<none>"),
                    ).joinToString("|"),
                )
            }
        }
    }

    private fun indexCreateSqls(schema: JSONObject): Set<String> {
        val entities = schema.getJSONObject("database").getJSONArray("entities")
        return buildSet {
            for (i in 0 until entities.length()) {
                val entity = entities.getJSONObject(i)
                val tableName = entity.getString("tableName")
                val indices: JSONArray = entity.optJSONArray("indices") ?: continue
                for (j in 0 until indices.length()) {
                    val sql = indices.getJSONObject(j)
                        .getString("createSql")
                        .replace("\${TABLE_NAME}", tableName)
                    add(sql)
                }
            }
        }
    }

    @Test
    fun schema4_preservesAllTablesAndColumnsFromSchema3() {
        val schema3 = readSchemaJson(3)
        val schema4 = readSchemaJson(4)

        assertEquals(3, schema3.getJSONObject("database").getInt("version"))
        assertEquals(4, schema4.getJSONObject("database").getInt("version"))

        val tables3 = entitiesByTableName(schema3)
        val tables4 = entitiesByTableName(schema4)

        assertEquals(16, tables3.size)
        assertEquals(tables3.keys, tables4.keys)

        tables3.forEach { (tableName, entity3) ->
            val entity4 = tables4.getValue(tableName)
            assertEquals(
                "Columns changed for table $tableName",
                columnSignatures(entity3),
                columnSignatures(entity4),
            )
            assertEquals(
                "Primary key changed for table $tableName",
                entity3.getJSONObject("primaryKey").toString(),
                entity4.getJSONObject("primaryKey").toString(),
            )
            assertEquals(
                "Foreign keys changed for table $tableName",
                (entity3.optJSONArray("foreignKeys") ?: JSONArray()).toString(),
                (entity4.optJSONArray("foreignKeys") ?: JSONArray()).toString(),
            )
        }
    }

    @Test
    fun migration3To4Sql_matchesExportedRoomSchema4IndexesExactly() {
        val indexes3 = indexCreateSqls(readSchemaJson(3))
        val indexes4 = indexCreateSqls(readSchemaJson(4))

        assertTrue("Existing v3 indexes must not be dropped", indexes4.containsAll(indexes3))

        val addedIndexes = indexes4 - indexes3
        assertEquals(7, addedIndexes.size)
        assertEquals(addedIndexes, MIGRATION_3_4_INDEX_STATEMENTS.toSet())
    }

    @Test
    fun migrationVersions_areContinuousFrom2To5() {
        assertEquals(2, MIGRATION_2_3.startVersion)
        assertEquals(3, MIGRATION_2_3.endVersion)
        assertEquals(3, MIGRATION_3_4.startVersion)
        assertEquals(4, MIGRATION_3_4.endVersion)
        assertEquals(4, MIGRATION_4_5.startVersion)
        assertEquals(5, MIGRATION_4_5.endVersion)
    }

    @Test
    fun schema5_addsLinkedTransactionIdColumnAndIndexToGroupSettlements() {
        val schema4 = readSchemaJson(4)
        val schema5 = readSchemaJson(5)
        assertEquals(5, schema5.getJSONObject("database").getInt("version"))

        val settlements5 = entitiesByTableName(schema5).getValue("group_settlements")
        val cols5 = columnSignatures(settlements5)
        assertTrue(cols5.any { it.startsWith("linkedTransactionId|INTEGER|false|") })

        val addedIndexes = indexCreateSqls(schema5) - indexCreateSqls(schema4)
        assertEquals(
            setOf("CREATE INDEX IF NOT EXISTS `index_group_settlements_linkedTransactionId` ON `group_settlements` (`linkedTransactionId`)"),
            addedIndexes,
        )
    }
}
