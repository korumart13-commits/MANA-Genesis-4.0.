package com.mana.launcher

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.Closeable
import java.io.EOFException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

/**
 * Bridges MANA's ACP stdio client to Hermes running under the separate Termux UID.
 *
 * Termux RUN_COMMAND starts the process in Termux's own app sandbox. A one-shot,
 * authenticated loopback TCP socket carries only the ACP byte stream between the
 * two processes. No shell is invoked by MANA and no Termux files are read directly.
 */
internal class HermesTermuxAcpBridgeServer : Closeable {
    class Endpoint internal constructor(val port: Int, internal val token: String)

    private val random = SecureRandom()
    private val token = ByteArray(32).also(random::nextBytes).let {
        Base64.getUrlEncoder().withoutPadding().encodeToString(it)
    }
    @Volatile private var listener: ServerSocket? = null
    @Volatile private var connection: Socket? = null

    @Synchronized
    fun start(): Endpoint {
        check(listener == null) { "Hermes Termux bridge is already started" }
        val server = ServerSocket()
        server.reuseAddress = false
        server.bind(InetSocketAddress(InetAddress.getByName(LOOPBACK), 0), 1)
        listener = server
        return Endpoint(server.localPort, token)
    }

    fun createRunCommandIntent(endpoint: Endpoint): Intent {
        require(endpoint.token == token) { "Endpoint does not belong to this bridge" }
        return Intent(ACTION_RUN_COMMAND)
            .setClassName(TERMUX_PACKAGE, TERMUX_RUN_COMMAND_SERVICE)
            .putExtra(EXTRA_COMMAND_PATH, TERMUX_PYTHON)
            .putExtra(
                EXTRA_ARGUMENTS,
                arrayOf("-c", PYTHON_BRIDGE_SCRIPT, endpoint.port.toString())
            )
            .putExtra(EXTRA_STDIN, endpoint.token + "\n")
            .putExtra(EXTRA_WORKDIR, TERMUX_HOME)
            .putExtra(EXTRA_BACKGROUND, true)
            .putExtra(EXTRA_COMMAND_LABEL, "MANA — Hermes Agent")
            .putExtra(
                EXTRA_COMMAND_DESCRIPTION,
                "Запуск Hermes ACP и защищённое локальное соединение с MANA"
            )
            .putExtra(
                EXTRA_COMMAND_HELP,
                "Требуются разрешение «Run commands in Termux environment» для MANA " +
                    "и параметр allow-external-apps=true в Termux."
            )
    }

    suspend fun awaitTransport(
        timeoutMillis: Long = DEFAULT_CONNECT_TIMEOUT_MS,
        onFailure: suspend (Exception) -> Unit = {}
    ): HermesAcpStdioTransport = withTimeout(timeoutMillis) {
        withContext(Dispatchers.IO) {
            require(timeoutMillis in 1_000L..MAX_CONNECT_TIMEOUT_MS) { "Invalid bridge timeout" }
            val server = checkNotNull(listener) { "Hermes Termux bridge has not started" }
            server.soTimeout = timeoutMillis.toInt()
            val socket = server.accept()
            try {
                require((socket.inetAddress as? InetAddress)?.isLoopbackAddress == true) {
                    "Hermes ACP bridge accepted a non-loopback peer"
                }
                socket.soTimeout = HANDSHAKE_TIMEOUT_MS
                val handshake = readHandshake(socket)
                val parts = handshake.split(' ')
                require(parts.size == 3 && parts[0] == HANDSHAKE_PREFIX) {
                    "Invalid Hermes Termux bridge handshake"
                }
                if (!constantTimeEquals(token, parts[1])) {
                    throw SecurityException("Hermes Termux bridge authentication failed")
                }
                when (parts[2]) {
                    "READY" -> Unit
                    "MISSING" -> throw IllegalStateException(
                        "Hermes Agent не найден в Termux. Сначала установи Hermes Agent в Termux."
                    )
                    else -> throw IllegalStateException("Hermes Termux bridge reported an invalid runtime state")
                }
                socket.soTimeout = 0
                connection = socket
                listener = null
                runCatching { server.close() }
                HermesAcpStdioTransport(
                    socket.getInputStream(),
                    socket.getOutputStream(),
                    onFailure = onFailure
                )
            } catch (error: Exception) {
                runCatching { socket.close() }
                throw error
            }
        }
    }

    private fun readHandshake(socket: Socket): String {
        val bytes = java.io.ByteArrayOutputStream()
        val input = socket.getInputStream()
        while (bytes.size() < MAX_HANDSHAKE_BYTES) {
            val value = input.read()
            if (value < 0) throw EOFException("Hermes Termux bridge closed during handshake")
            if (value == '\n'.code) {
                val line = bytes.toByteArray()
                val length = if (line.lastOrNull() == '\r'.code.toByte()) line.size - 1 else line.size
                return String(line, 0, length, StandardCharsets.US_ASCII)
            }
            bytes.write(value)
        }
        throw IllegalArgumentException("Hermes Termux bridge handshake is too large")
    }

    private fun constantTimeEquals(expected: String, actual: String): Boolean =
        MessageDigest.isEqual(
            expected.toByteArray(StandardCharsets.UTF_8),
            actual.toByteArray(StandardCharsets.UTF_8)
        )

    @Synchronized
    override fun close() {
        runCatching { listener?.close() }
        listener = null
        runCatching { connection?.close() }
        connection = null
    }

    companion object {
        const val ACTION_RUN_COMMAND = "com.termux.RUN_COMMAND"
        const val TERMUX_PACKAGE = "com.termux"
        const val TERMUX_RUN_COMMAND_SERVICE = "com.termux.app.RunCommandService"
        const val TERMUX_PYTHON = "/data/data/com.termux/files/usr/bin/python"
        const val TERMUX_HOME = "/data/data/com.termux/files/home"
        const val TERMUX_WORKSPACE = "/data/data/com.termux/files/home/.mana-hermes-workspace"
        const val RUN_COMMAND_PERMISSION = "com.termux.permission.RUN_COMMAND"
        const val EXTRA_COMMAND_PATH = "com.termux.RUN_COMMAND_PATH"
        const val EXTRA_ARGUMENTS = "com.termux.RUN_COMMAND_ARGUMENTS"
        const val EXTRA_STDIN = "com.termux.RUN_COMMAND_STDIN"
        const val EXTRA_WORKDIR = "com.termux.RUN_COMMAND_WORKDIR"
        const val EXTRA_BACKGROUND = "com.termux.RUN_COMMAND_BACKGROUND"
        const val EXTRA_COMMAND_LABEL = "com.termux.RUN_COMMAND_LABEL"
        const val EXTRA_COMMAND_DESCRIPTION = "com.termux.RUN_COMMAND_DESCRIPTION"
        const val EXTRA_COMMAND_HELP = "com.termux.RUN_COMMAND_HELP"
        const val DEFAULT_CONNECT_TIMEOUT_MS = 20_000L
        const val MAX_CONNECT_TIMEOUT_MS = 60_000L
        private const val LOOPBACK = "127.0.0.1"
        private const val HANDSHAKE_PREFIX = "MANA-HERMES-ACP/1"
        private const val MAX_HANDSHAKE_BYTES = 256
        private const val HANDSHAKE_TIMEOUT_MS = 5_000

        /**
         * This Python shim is passed as argv to Termux's Python interpreter. It does not
         * invoke a shell, and it never prints to the ACP stream. stdout/stderr from Hermes
         * remain separated; stderr stays in Termux's command log.
         */
        private val PYTHON_BRIDGE_SCRIPT = """
import socket, subprocess, threading, sys, shutil, os
port = int(sys.argv[1])
token = sys.stdin.readline().strip()
acp = shutil.which("hermes-acp")
hermes = shutil.which("hermes")
command = [acp] if acp else ([hermes, "acp"] if hermes else None)
workspace = os.path.expanduser("~/.mana-hermes-workspace")
os.makedirs(workspace, exist_ok=True)
sock = socket.create_connection(("127.0.0.1", port), timeout=15)
sock.sendall(("MANA-HERMES-ACP/1 " + token + (" READY" if command else " MISSING") + "\n").encode("ascii"))
if command is None:
    sock.close()
    raise SystemExit(127)
sock.settimeout(None)
proc = subprocess.Popen(command, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=None, bufsize=0)
def pump(source, target):
    try:
        while True:
            chunk = source.read(65536)
            if not chunk:
                break
            target.write(chunk)
            target.flush()
    except (BrokenPipeError, OSError, ValueError):
        pass
    finally:
        try:
            target.close()
        except Exception:
            pass
up = threading.Thread(target=pump, args=(sock.makefile("rb", 0), proc.stdin), daemon=True)
down = threading.Thread(target=pump, args=(proc.stdout, sock.makefile("wb", 0)), daemon=True)
up.start()
down.start()
# Either Hermes exits or the MANA-owned socket closes. Never leave Hermes orphaned.
while proc.poll() is None and up.is_alive():
    up.join(timeout=0.2)
if proc.poll() is None:
    try:
        proc.terminate()
    except ProcessLookupError:
        pass
    try:
        code = proc.wait(timeout=5)
    except subprocess.TimeoutExpired:
        proc.kill()
        code = proc.wait()
else:
    code = proc.wait()
down.join(timeout=2)
try:
    sock.shutdown(socket.SHUT_RDWR)
except OSError:
    pass
sock.close()
raise SystemExit(code)
        """.trimIndent()
    }
}

/** Process-lifetime owner for the optional Termux-hosted Hermes runtime. */
internal class HermesTermuxRuntimeConnector(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()
    private val uiCallbacks = HermesTermuxUiCallbackRouter()
    @Volatile private var bridge: HermesTermuxAcpBridgeServer? = null
    @Volatile private var transport: HermesAcpStdioTransport? = null
    @Volatile private var client: HermesAcpClient? = null
    @Volatile private var callbackToken: HermesTermuxUiCallbackRouter.BindingToken? = null
    @Volatile private var closed = false

    val isConnected: Boolean get() = !closed && client != null && transport != null

    suspend fun connect(
        permissionHandler: HermesAcpPermissionHandler? = null,
        onSessionUpdate: suspend (HermesAcpSessionUpdate) -> Unit = {},
        onTransportFailure: suspend (Exception) -> Unit = {},
        onCallbacksBound: (HermesTermuxUiCallbackRouter.BindingToken) -> Unit = {}
    ): HermesAcpClient = mutex.withLock {
        check(!closed) { "Hermes Termux connector is closed" }
        val bindingToken = uiCallbacks.bind(permissionHandler, onSessionUpdate, onTransportFailure)
        callbackToken = bindingToken
        onCallbacksBound(bindingToken)
        client?.let { return@withLock it }

        val server = HermesTermuxAcpBridgeServer()
        bridge = server
        try {
            val endpoint = server.start()
            checkNotNull(appContext.startService(server.createRunCommandIntent(endpoint))) {
                "Termux did not accept the Hermes launch command"
            }
            var connectedTransport: HermesAcpStdioTransport? = null
            val stdio = server.awaitTransport(onFailure = { error ->
                android.util.Log.e("MANA-Hermes", "Hermes ACP transport failed", error)
                synchronized(this@HermesTermuxRuntimeConnector) {
                    if (
                        connectedTransport != null &&
                        transport === connectedTransport &&
                        bridge === server
                    ) {
                        client = null
                        transport = null
                        bridge = null
                    }
                }
                server.close()
                uiCallbacks.onTransportFailure(error)
            })
            connectedTransport = stdio
            synchronized(this) {
                check(!closed && bridge === server) { "Hermes connection was cancelled while starting" }
                transport = stdio
            }
            stdio.setServerRequestHandler(uiCallbacks::handlePermissionRequest)
            stdio.start(scope)
            val acp = HermesAcpClient(
                transport = stdio,
                onSessionUpdate = uiCallbacks::onSessionUpdate
            )
            acp.initialize()
            synchronized(this) {
                check(!closed && bridge === server && transport === stdio) {
                    "Hermes connection ended before ACP initialization completed"
                }
                client = acp
            }
            acp
        } catch (error: Exception) {
            transport?.close()
            transport = null
            server.close()
            bridge = null
            uiCallbacks.clear(bindingToken)
            if (callbackToken == bindingToken) callbackToken = null
            throw error
        }
    }

    fun activeClient(): HermesAcpClient? = client

    /** Current UI owner token, captured by the Activity that initiated/reused this connection. */
    fun currentUiCallbackToken(): HermesTermuxUiCallbackRouter.BindingToken? = callbackToken

    /** Detaches only the requesting Activity; a stale Activity cannot clear a newer binding. */
    @Synchronized
    fun clearUiCallbacks(token: HermesTermuxUiCallbackRouter.BindingToken?) {
        uiCallbacks.clear(token)
        if (token == null || token == callbackToken) callbackToken = null
    }

    @Synchronized
    fun disconnect() {
        uiCallbacks.clear()
        callbackToken = null
        client = null
        transport?.close()
        transport = null
        bridge?.close()
        bridge = null
    }

    override fun close() {
        if (closed) return
        closed = true
        disconnect()
        scope.cancel()
    }
}
