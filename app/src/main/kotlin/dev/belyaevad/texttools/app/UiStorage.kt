package dev.belyaevad.texttools.app

import dev.belyaevad.texttools.app.ui.UiText
import dev.belyaevad.texttools.app.ui.uiText
import dev.belyaevad.texttools.domain.AppException
import dev.belyaevad.texttools.domain.ErrorReason
import dev.belyaevad.texttools.platform.win.SecretSlot
import dev.belyaevad.texttools.platform.win.SecretStoreException
import dev.belyaevad.texttools.platform.win.UserSecrets
import dev.belyaevad.texttools.platform.win.userDataRoot
import texttools.app.generated.resources.Res
import texttools.app.generated.resources.app_secret_unreadable
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

private val SECRET_UNREADABLE = uiText(Res.string.app_secret_unreadable)

internal fun dataDirectory(): Path = userDataRoot()

/** A blank value must not replace a stored secret that cannot be read here, unless [cleared] says the user turned it off. */
internal fun secretWritable(
    value: String,
    storedUnreadable: Boolean,
    cleared: Boolean = false,
): Boolean = value.isNotBlank() || !storedUnreadable || cleared

/** The reason to show when a saved key or proxy exists but cannot be decrypted here. */
internal fun secretNote(secrets: UserSecrets): UiText? =
    SECRET_UNREADABLE.takeIf { secretUnreadable(secrets, SecretSlot.ApiKey) || secretUnreadable(secrets, SecretSlot.ProxyUrl) }

internal fun hasApiKey(secrets: UserSecrets): Boolean = !secretOrNull(secrets, SecretSlot.ApiKey).isNullOrBlank()

/** An unreadable secret (a blob from another account) reads as absent here; startup tells the user why. */
internal fun secretOrNull(
    secrets: UserSecrets,
    slot: SecretSlot,
): String? =
    try {
        secrets.get(slot)
    } catch (_: SecretStoreException) {
        null
    }

internal fun secretUnreadable(
    secrets: UserSecrets,
    slot: SecretSlot,
): Boolean =
    try {
        secrets.get(slot)
        false
    } catch (_: SecretStoreException) {
        true
    }

internal fun readApiKey(secrets: UserSecrets): String =
    try {
        secrets.get(SecretSlot.ApiKey).orEmpty()
    } catch (e: SecretStoreException) {
        throw AppException(ErrorReason.SECRET_STORE_UNAVAILABLE, cause = e)
    }

internal fun putUnlessUnreadable(
    secrets: UserSecrets,
    slot: SecretSlot,
    value: String,
    cleared: Boolean = false,
) {
    if (secretWritable(value, secretUnreadable(secrets, slot), cleared)) secrets.put(slot, value)
}

internal fun prepareUserData(
    dest: Path = userDataRoot(),
    localAppData: String? = System.getenv("LOCALAPPDATA"),
) {
    val local = localAppData?.takeIf { it.isNotBlank() }
    val source = local?.let { Path.of(it, "TextTools") }
    if (source == null || source == dest) return
    Files.createDirectories(dest)
    if (copyIfMissing(source.resolve("texttools.db"), dest.resolve("texttools.db"))) {
        copyIfMissing(source.resolve("texttools.db-wal"), dest.resolve("texttools.db-wal"))
        copyIfMissing(source.resolve("texttools.db-shm"), dest.resolve("texttools.db-shm"))
    }
    for (name in listOf("ui.properties", "TextTools_last.txt", "sentry.properties")) {
        copyIfMissing(source.resolve(name), dest.resolve(name))
    }
    moveNewerWindowPositions(source.resolve("windows.properties"), dest.resolve("windows.properties"))
    val secrets = source.resolve("secrets")
    if (Files.isDirectory(secrets)) {
        val secretDest = dest.resolve("secrets")
        Files.createDirectories(secretDest)
        Files.list(secrets).use { stream ->
            stream
                .filter { file -> Files.isRegularFile(file) && file.fileName.toString().endsWith(".dpapi") }
                .forEach { file ->
                    copyIfMissing(file, secretDest.resolve(file.fileName))
                }
        }
    }
}

private fun copyIfMissing(
    from: Path,
    to: Path,
): Boolean {
    if (!Files.isRegularFile(from) || Files.exists(to)) return false
    Files.copy(from, to)
    return true
}

/** Older builds wrote this file into the install folder. Keep the newer copy, then remove the install-folder one. */
private fun moveNewerWindowPositions(
    from: Path,
    to: Path,
) {
    if (!Files.isRegularFile(from) || from == to) return
    val sourceTime = Files.getLastModifiedTime(from)
    val destTime = if (Files.isRegularFile(to)) Files.getLastModifiedTime(to) else null
    if (destTime == null || sourceTime > destTime) {
        Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING)
    }
    Files.deleteIfExists(from)
}
