package dev.belyaevad.texttools.platform.win

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.Crypt32Util
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinCrypt
import com.sun.jna.platform.win32.WinReg
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

private const val RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"
private const val RUN_PATH = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
private const val RUN_VALUE = "TextTools"

/** HKCU Run command. Building it does not write the registry. */
data class RunCommand(
    val key: String,
    val valueName: String,
    val command: String,
)

/**
 * The autostart command for an installed TextTools exe.
 * The path is quoted. A script path is rejected. Nothing is written to this machine.
 */
fun installedAutostart(exe: Path): RunCommand {
    val absolute = exe.toAbsolutePath().normalize()
    val fileName = absolute.fileName.toString()
    require(fileName.endsWith(".exe", ignoreCase = true)) {
        "Autostart is only built for an installed exe"
    }
    val text = absolute.toString()
    require(!(text.indexOf('"') >= 0 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0)) {
        "The installed exe path cannot be written into the autostart command"
    }
    return RunCommand(RUN_KEY, "TextTools", "\"$text\"")
}

/**
 * The running program, when it is an installed exe.
 * `java.exe` and `javaw.exe` are the development launch, not an install.
 */
fun currentInstalledExe(): Path? {
    val command =
        ProcessHandle
            .current()
            .info()
            .command()
            .orElse("")
    return if (command.isBlank()) null else installedExeOrNull(Path.of(command))
}

/** An installed exe path, or null for a script, Java, or a path that cannot be quoted. */
fun installedExeOrNull(path: Path): Path? {
    val name = path.fileName?.toString().orEmpty()
    val allowed =
        name.endsWith(".exe", ignoreCase = true) &&
            !name.equals("java.exe", ignoreCase = true) &&
            !name.equals("javaw.exe", ignoreCase = true)
    return if (!allowed) {
        null
    } else {
        try {
            installedAutostart(path)
            path.toAbsolutePath().normalize()
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

/**
 * The saved checkbox wins after the user has stored it.
 * Before that, the installer registry value is the choice. A missing value is off.
 */
fun autostartEnabled(
    stored: Boolean?,
    registryMatches: Boolean,
): Boolean = stored ?: registryMatches

/**
 * Writes or removes the HKCU Run value for an installed exe.
 * A development launch has no exe and this call does nothing.
 * A refused registry call is ignored, as the old `reg.exe` exit codes were: it must not stop the start or Settings.
 */
class WindowsRunKey internal constructor(
    private val isWindows: () -> Boolean,
    private val valueExists: () -> Boolean,
    private val readRaw: () -> Any?,
    private val writeString: (String) -> Unit,
    private val deleteValue: () -> Unit,
) {
    constructor() : this(
        isWindows = ::windowsHost,
        valueExists = { Advapi32Util.registryValueExists(WinReg.HKEY_CURRENT_USER, RUN_PATH, RUN_VALUE) },
        readRaw = { Advapi32Util.registryGetValue(WinReg.HKEY_CURRENT_USER, RUN_PATH, RUN_VALUE) },
        writeString = { value ->
            Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, RUN_PATH) // reg add created a missing Run key too
            Advapi32Util.registrySetStringValue(WinReg.HKEY_CURRENT_USER, RUN_PATH, RUN_VALUE, value)
        },
        deleteValue = { Advapi32Util.registryDeleteValue(WinReg.HKEY_CURRENT_USER, RUN_PATH, RUN_VALUE) },
    )

    @Suppress("TooGenericExceptionCaught") // JNA Advapi32Util throws RuntimeException on unexpected registry value types.
    fun read(): String? {
        if (!isWindows()) return null
        return try {
            if (valueExists()) readRaw() as? String else null
        } catch (_: Win32Exception) {
            null
        } catch (_: RuntimeException) {
            null // A value that is not a string reads as "no TextTools command".
        }
    }

    fun apply(
        enabled: Boolean,
        exe: Path,
    ) {
        if (!isWindows()) return
        val desired = if (enabled) installedAutostart(exe).command else null
        try {
            if (desired == null) {
                if (valueExists()) deleteValue()
            } else if (read() != desired) {
                writeString(desired)
            }
        } catch (_: Win32Exception) {
            // A refused write leaves the value as it was; the next start or save tries again.
        }
    }
}

/** API key and proxy URL. Both live in the current-user secret store, never in SQLite. */
enum class SecretSlot { ApiKey, ProxyUrl }

/** The OS secret store is missing or refused the call. The message never contains the secret. */
class SecretStoreException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

internal interface SecretProtector {
    fun protect(plain: ByteArray): ByteArray

    fun unprotect(blob: ByteArray): ByteArray
}

internal interface SecretBytes {
    fun read(slot: SecretSlot): ByteArray?

    fun write(
        slot: SecretSlot,
        blob: ByteArray,
    )
}

/**
 * Current-user secrets. [get] returns null when the slot is empty.
 * A missing directory or a protector that would store the plaintext is an error, not a password file.
 * Values are not logged.
 */
class UserSecrets internal constructor(
    private val bytes: SecretBytes,
    private val protector: SecretProtector,
) {
    fun get(slot: SecretSlot): String? {
        val blob = bytes.read(slot) ?: return null
        val plain = protector.unprotect(blob)
        return try {
            plain.toString(Charsets.UTF_8)
        } finally {
            plain.fill(0)
        }
    }

    fun put(
        slot: SecretSlot,
        value: String,
    ) {
        val plain = value.encodeToByteArray()
        try {
            val blob = protector.protect(plain)
            if (blob.contentEquals(plain)) {
                throw SecretStoreException("The Windows secret store is unavailable")
            }
            bytes.write(slot, blob)
        } finally {
            plain.fill(0)
        }
    }
}

internal fun userSecrets(
    root: Path,
    protector: SecretProtector,
): UserSecrets = UserSecrets(DirectorySecretBytes(root), protector)

fun userDataRoot(): Path {
    val roaming = System.getenv("APPDATA")
    return if (roaming.isNullOrBlank()) {
        Path.of(System.getProperty("user.home"), "AppData", "Roaming", "TextTools")
    } else {
        Path.of(roaming, "TextTools")
    }
}

/**
 * DPAPI store under `%APPDATA%\TextTools\secrets`.
 * Ciphertext only. If the directory cannot be created, this throws and writes nothing.
 */
fun openUserSecretStore(): UserSecrets {
    val root = userDataRoot().resolve("secrets")
    try {
        Files.createDirectories(root)
    } catch (_: IOException) {
        throw SecretStoreException("The Windows secret store is unavailable")
    }
    return userSecrets(root, DpapiProtector)
}

private class DirectorySecretBytes(
    private val root: Path,
) : SecretBytes {
    override fun read(slot: SecretSlot): ByteArray? {
        val path = file(slot)
        // Only a file known to be absent is "no secret"; one that cannot be inspected is an error.
        if (Files.notExists(path)) return null
        return try {
            Files.readAllBytes(path)
        } catch (_: IOException) {
            throw SecretStoreException("The Windows secret store is unavailable")
        }
    }

    override fun write(
        slot: SecretSlot,
        blob: ByteArray,
    ) {
        if (!Files.isDirectory(root)) {
            throw SecretStoreException("The Windows secret store is unavailable")
        }
        try {
            Files.write(file(slot), blob)
        } catch (_: IOException) {
            throw SecretStoreException("The Windows secret store is unavailable")
        }
    }

    private fun file(slot: SecretSlot): Path =
        root.resolve(
            when (slot) {
                SecretSlot.ApiKey -> "api-key.dpapi"
                SecretSlot.ProxyUrl -> "proxy-url.dpapi"
            },
        )
}

internal object DpapiProtector : SecretProtector {
    override fun protect(plain: ByteArray): ByteArray =
        runDpapi {
            Crypt32Util.cryptProtectData(plain, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN)
                ?: throw SecretStoreException("The Windows secret store is unavailable")
        }

    override fun unprotect(blob: ByteArray): ByteArray =
        runDpapi { Crypt32Util.cryptUnprotectData(blob, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN) ?: ByteArray(0) }

    private inline fun runDpapi(block: () -> ByteArray): ByteArray {
        if (!windowsHost()) throw SecretStoreException("The Windows secret store is unavailable")
        return try {
            block()
        } catch (error: Win32Exception) {
            throw SecretStoreException("The Windows secret store is unavailable (${error.errorCode})", error)
        }
    }
}
