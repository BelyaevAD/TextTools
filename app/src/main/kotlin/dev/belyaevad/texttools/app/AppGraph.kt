package dev.belyaevad.texttools.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import dev.belyaevad.texttools.data.AppWebSearch
import dev.belyaevad.texttools.data.LlmClient
import dev.belyaevad.texttools.data.PriceCatalogue
import dev.belyaevad.texttools.data.TextToolsStore
import dev.belyaevad.texttools.data.db.TextToolsDatabase
import dev.belyaevad.texttools.platform.ClipboardProtocol
import dev.belyaevad.texttools.platform.win.ForegroundWatch
import dev.belyaevad.texttools.platform.win.GlobalChord
import dev.belyaevad.texttools.platform.win.UserSecrets
import dev.belyaevad.texttools.platform.win.WinHotkeys
import dev.belyaevad.texttools.platform.win.openUserSecretStore
import dev.belyaevad.texttools.platform.win.userDataRoot
import dev.belyaevad.texttools.platform.win.windowsClipboard
import io.ktor.client.HttpClient
import java.nio.file.Files
import java.nio.file.Path

/**
 * Desktop wiring. Construction does not call [WinHotkeys.start], [ForegroundWatch.start], or open a window.
 * The API key and the proxy URL stay in [secrets]. Neither is written to the log or to SQLite.
 */
class AppGraph(
    onChord: (GlobalChord) -> Unit,
) : AutoCloseable {
    val secrets: UserSecrets = openUserSecretStore()

    private val driver: JdbcSqliteDriver = openDatabase()

    val store: TextToolsStore = TextToolsStore(driver)

    private val direct: HttpClient = directClient(secrets)

    private val proxied: HttpClient = proxiedClient({ readProxy(secrets) })

    val llm: LlmClient = LlmClient(http = direct, proxied = proxied)

    val search: AppWebSearch = AppWebSearch(http = direct, proxied = proxied)

    val catalogue: PriceCatalogue = PriceCatalogue(http = direct, proxied = proxied)

    val watch: ForegroundWatch = ForegroundWatch()

    val clipboard: ClipboardProtocol = ClipboardProtocol(windowsClipboard(watch))

    val hotkeys: WinHotkeys = WinHotkeys(onChord)

    /**
     * Settings probes: the real clients and route rules, with the unsaved [proxy] from the form.
     * A blank proxy goes through [direct], which still refuses while the saved proxy cannot be read.
     */
    suspend fun <T> probe(
        proxy: String,
        block: suspend (LlmClient) -> T,
    ): T = proxiedClient({ proxy }).use { block(LlmClient(http = direct, proxied = it)) }

    /** Closes the clients and the database. Stops the hotkey loop only when [WinHotkeys.start] was called later. */
    override fun close() {
        hotkeys.stop()
        direct.close()
        proxied.close()
        driver.close()
    }
}

private const val DATABASE_FILE = "texttools.db"

private fun openDatabase(): JdbcSqliteDriver {
    val file = userDataRoot().resolve(DATABASE_FILE)
    Files.createDirectories(file.parent)
    val driver = JdbcSqliteDriver(sqliteUrl(file))
    val schema = TextToolsDatabase.Schema
    val existing = userVersion(driver)
    when {
        existing == 0L -> {
            schema.create(driver)
            setUserVersion(driver, schema.version)
        }

        existing < schema.version -> {
            schema.migrate(driver, existing, schema.version)
            setUserVersion(driver, schema.version)
        }
    }
    return driver
}

private fun sqliteUrl(file: Path): String = "jdbc:sqlite:${file.toString().replace('\\', '/')}"

private fun userVersion(driver: JdbcSqliteDriver): Long =
    driver.getConnection().createStatement().use { statement ->
        statement.executeQuery("PRAGMA user_version").use { rows ->
            check(rows.next())
            rows.getLong(1)
        }
    }

private fun setUserVersion(
    driver: JdbcSqliteDriver,
    version: Long,
) {
    driver.getConnection().createStatement().use { statement ->
        statement.execute("PRAGMA user_version = $version")
    }
}
