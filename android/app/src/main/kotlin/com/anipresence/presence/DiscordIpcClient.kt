package com.anipresence.presence

import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Discord IPC transport over a local socket.
 *
 * Discord exposes Rich Presence through a local IPC socket (`discord-ipc-N`).
 * On stock Android the Discord app does not expose one, so the socket path is
 * user-configurable and the UI reports the real connection state instead of
 * pretending. The protocol frames and payloads are produced by the Rust core.
 *
 * Nothing here authenticates a Discord user account: the handshake only uses a
 * public application ID.
 */
class DiscordIpcClient(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    sealed interface State {
        data object Disconnected : State

        data object Connecting : State

        data object Ready : State

        data class Failed(val reason: String) : State
    }

    private data class Frame(val op: Int, val payload: String)

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val _state = MutableStateFlow<State>(State.Disconnected)
    val state: StateFlow<State> = _state.asStateFlow()

    private var socket: LocalSocket? = null
    private var output: OutputStream? = null
    private var connectionJob: Job? = null

    fun connect(socketPath: String, handshakePayload: String) {
        disconnect()
        _state.value = State.Connecting
        connectionJob = scope.launch {
            try {
                val socket = LocalSocket()
                socket.connect(
                    LocalSocketAddress(socketPath, LocalSocketAddress.Namespace.FILESYSTEM),
                )
                socket.soTimeout = READ_TIMEOUT_MS
                this@DiscordIpcClient.socket = socket
                val output = socket.outputStream
                this@DiscordIpcClient.output = output
                writeFrame(output, OP_HANDSHAKE, handshakePayload)

                val input = socket.inputStream
                var ready = false
                while (!ready) {
                    val frame = readFrame(input) ?: throw IOException("Discord closed the connection")
                    when (frame.op) {
                        OP_CLOSE -> throw IOException("Discord rejected the handshake")
                        OP_PING -> writeFrame(output, OP_PONG, frame.payload)
                        OP_FRAME -> if (isReady(frame.payload)) ready = true
                    }
                }
                _state.value = State.Ready
                readLoop(input)
            } catch (exception: Exception) {
                if (_state.value != State.Disconnected) {
                    _state.value = State.Failed(exception.message ?: "connection failed")
                }
            } finally {
                closeQuietly()
            }
        }
    }

    /** Sends a `SET_ACTIVITY` payload built by the Rust core. */
    suspend fun send(payload: String): Boolean = withContext(ioDispatcher) {
        val output = output ?: return@withContext false
        try {
            writeFrame(output, OP_FRAME, payload)
            true
        } catch (_: IOException) {
            false
        }
    }

    fun disconnect() {
        connectionJob?.cancel()
        connectionJob = null
        closeQuietly()
        _state.value = State.Disconnected
    }

    private fun readLoop(input: InputStream) {
        while (true) {
            val frame = readFrame(input) ?: break
            when (frame.op) {
                OP_PING -> {
                    val currentOutput = output
                    if (currentOutput != null) {
                        writeFrame(currentOutput, OP_PONG, frame.payload)
                    }
                }

                OP_CLOSE -> break
            }
        }
        if (_state.value == State.Ready) {
            _state.value = State.Failed("Discord closed the connection")
        }
        closeQuietly()
    }

    private fun readFrame(input: InputStream): Frame? {
        val header = ByteArray(HEADER_BYTES)
        var read = 0
        while (read < HEADER_BYTES) {
            val count = input.read(header, read, HEADER_BYTES - read)
            if (count < 0) {
                if (read == 0) return null
                throw IOException("truncated frame")
            }
            read += count
        }
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val op = buffer.int
        val length = buffer.int
        if (length < 0 || length > MAX_PAYLOAD_BYTES) {
            throw IOException("invalid frame length")
        }
        val payload = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val count = input.read(payload, offset, length - offset)
            if (count < 0) throw IOException("truncated payload")
            offset += count
        }
        return Frame(op, String(payload, Charsets.UTF_8))
    }

    private fun writeFrame(output: OutputStream, op: Int, payload: String) {
        val payloadBytes = payload.toByteArray(Charsets.UTF_8)
        val header = ByteBuffer.allocate(HEADER_BYTES)
            .order(ByteOrder.LITTLE_ENDIAN)
            .putInt(op)
            .putInt(payloadBytes.size)
            .array()
        synchronized(output) {
            output.write(header)
            output.write(payloadBytes)
            output.flush()
        }
    }

    private fun isReady(payload: String): Boolean =
        payload.contains("\"evt\"") && payload.contains("\"READY\"")

    @Synchronized
    private fun closeQuietly() {
        output = null
        val socket = socket
        this.socket = null
        try {
            socket?.close()
        } catch (_: IOException) {
            // Already closed.
        }
    }

    private companion object {
        const val OP_HANDSHAKE = 0
        const val OP_FRAME = 1
        const val OP_CLOSE = 2
        const val OP_PING = 3
        const val OP_PONG = 4
        const val HEADER_BYTES = 8
        const val MAX_PAYLOAD_BYTES = 1 shl 20
        const val READ_TIMEOUT_MS = 20_000
    }
}
