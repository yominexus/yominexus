package suwayomi.tachidesk.server.database

import io.github.oshai.kotlinlogging.KotlinLogging
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.exists
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import suwayomi.tachidesk.graphql.types.DatabaseType
import suwayomi.tachidesk.server.ApplicationDirs
import suwayomi.tachidesk.server.serverConfig
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

/**
 * Lets a database created by the official Suwayomi-Server continue with the YomiNexus migrations.
 *
 * Both number their migrations from 65 on differently. The official ones are included here as
 * M0081 to M0085 and tolerate running twice, so forgetting them lets M0065 onwards run in order.
 */
object SuwayomiDatabase {
    private const val FIRST_DIFFERENT_VERSION = 65
    private const val ADD_USERS = "AddUsers"

    private val officialMigrations =
        listOf(
            "FixSecondsFallbackUploadDate",
            ADD_USERS,
            "AddChapterIndexes",
            "MoveKoreaderHashToChapter",
            "AddStubSourceTable",
        )

    private val logger = KotlinLogging.logger {}

    fun isOfficial(migrations: List<String>): Boolean {
        if (migrations.firstOrNull() != officialMigrations.first()) return false
        check(migrations == officialMigrations.take(migrations.size)) {
            "This database was used by a Suwayomi-Server version that YomiNexus cannot take over yet. " +
                "Update YomiNexus and try again. The database was not changed."
        }
        return true
    }

    fun adopt() {
        val migrations = transaction { appliedMigrations() }
        if (!isOfficial(migrations)) return

        logger.info { "Taking over the database of an official Suwayomi-Server" }
        if (serverConfig.databaseType.value == DatabaseType.H2) backup()

        transaction {
            if (ADD_USERS in migrations) restoreLibraryColumns()
            exec("DELETE FROM migrations WHERE version >= $FIRST_DIFFERENT_VERSION")
        }
    }

    private fun JdbcTransaction.appliedMigrations(): List<String> {
        if (!Table("migrations").exists()) return emptyList()
        return exec("SELECT name FROM migrations WHERE version >= $FIRST_DIFFERENT_VERSION ORDER BY version") { rows ->
            buildList { while (rows.next()) add(rows.getString(1)) }
        }.orEmpty()
    }

    private fun backup() {
        val file = File(Injekt.get<ApplicationDirs>().dataRoot, "database-before-yominexus.zip")
        if (file.exists()) return
        transaction { exec("BACKUP TO '${file.absolutePath.replace("'", "''")}'") }
        logger.info { "Saved the previous database to $file" }
    }

    /** The official AddUsers drops these, while the archive still reads the admin's library from them. */
    private fun JdbcTransaction.restoreLibraryColumns() {
        // M0082 creates this trigger again. Until then it would look for archive columns that do not exist yet.
        exec(
            when (serverConfig.databaseType.value) {
                DatabaseType.H2 -> "DROP TRIGGER IF EXISTS update_manga_bump_user_versions"
                DatabaseType.POSTGRESQL -> "DROP TRIGGER IF EXISTS update_manga_bump_user_versions ON manga"
            },
        )
        exec("ALTER TABLE manga ADD COLUMN IF NOT EXISTS in_library BOOLEAN DEFAULT FALSE NOT NULL")
        exec("ALTER TABLE manga ADD COLUMN IF NOT EXISTS in_library_at BIGINT DEFAULT 0 NOT NULL")
        exec(
            """
            UPDATE manga SET
                in_library = TRUE,
                in_library_at = (SELECT mu.in_library_at FROM mangauser mu WHERE mu.manga = manga.id AND mu.user_id = 1)
            WHERE id IN (SELECT mu.manga FROM mangauser mu WHERE mu.user_id = 1 AND mu.in_library)
            """.trimIndent(),
        )
    }
}
