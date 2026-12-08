// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.openbuds.protocol.LinkTransport
import java.io.IOException
import java.util.UUID

/**
 * Classic Bluetooth RFCOMM transport supporting SDP UUID lookup (secure & insecure)
 * plus optional reflection channel fallback (e.g., ch 15 for Nothing/CMF, ch 3 for Jabra).
 */
class RfcommTransport(
    private val device: BluetoothDevice,
    private val uuids: List<String>,
    private val fallbackChannel: Int?,
    private val preferInsecure: Boolean = false,
) : LinkTransport {
    @Volatile
    private var socket: BluetoothSocket? = null
    @Volatile
    private var closedByCaller: Boolean = false
    private val writeMutex = Mutex()

    @SuppressLint("MissingPermission")
    override suspend fun connect() = withContext(Dispatchers.IO) {
        closedByCaller = false
        var lastError: Throwable? = null
        val securityOrder = if (preferInsecure) listOf(false, true) else listOf(true, false)
        for (rawUuid in uuids) {
            val uuid = UUID.fromString(rawUuid)
            for (secure in securityOrder) {
                if (closedByCaller || !currentCoroutineContext().isActive) {
                    throw CancellationException("RFCOMM connect cancelled")
                }
                var candidate: BluetoothSocket? = null
                try {
                    candidate = if (secure) {
                        device.createRfcommSocketToServiceRecord(uuid)
                    } else {
                        device.createInsecureRfcommSocketToServiceRecord(uuid)
                    }
                    socket = candidate
                    candidate.connect()
                    return@withContext
                } catch (ce: CancellationException) {
                    runCatching { candidate?.close() }
                    if (socket === candidate) socket = null
                    throw ce
                } catch (t: Throwable) {
                    runCatching { candidate?.close() }
                    if (socket === candidate) socket = null
                    if (closedByCaller || !currentCoroutineContext().isActive) {
                        throw CancellationException("RFCOMM connect cancelled")
                    }
                    lastError = t
                }
            }
        }

        if (fallbackChannel != null) {
            val methodOrder = if (preferInsecure) {
                listOf("createInsecureRfcommSocket", "createRfcommSocket")
            } else {
                listOf("createRfcommSocket", "createInsecureRfcommSocket")
            }
            for (methodName in methodOrder) {
                if (closedByCaller || !currentCoroutineContext().isActive) {
                    throw CancellationException("RFCOMM connect cancelled")
                }
                var candidate: BluetoothSocket? = null
                try {
                    val method = device.javaClass.getMethod(methodName, Int::class.javaPrimitiveType)
                    candidate = method.invoke(device, fallbackChannel) as BluetoothSocket
                    socket = candidate
                    candidate.connect()
                    return@withContext
                } catch (ce: CancellationException) {
                    runCatching { candidate?.close() }
                    if (socket === candidate) socket = null
                    throw ce
                } catch (t: Throwable) {
                    runCatching { candidate?.close() }
                    if (socket === candidate) socket = null
                    if (closedByCaller || !currentCoroutineContext().isActive) {
                        throw CancellationException("RFCOMM connect cancelled")
                    }
                    lastError = t
                }
            }
        }

        throw IOException("RFCOMM connection failed (channel held or unavailable)", lastError)
    }

    override suspend fun write(data: ByteArray) = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            val stream = socket?.outputStream ?: throw IOException("Socket not connected")
            stream.write(data)
            stream.flush()
        }
    }

    override fun reads(): Flow<ByteArray> = flow {
        val stream = socket?.inputStream ?: throw IOException("Socket not connected")
        val buf = ByteArray(1024)
        while (!closedByCaller) {
            val count = try {
                stream.read(buf)
            } catch (e: IOException) {
                if (closedByCaller) break
                throw e
            }
            if (count <= 0) {
                if (closedByCaller) break
                throw IOException("RFCOMM stream closed (read=$count)")
            }
            emit(buf.copyOf(count))
        }
    }.flowOn(Dispatchers.IO)

    override fun close() {
        closedByCaller = true
        runCatching { socket?.close() }
        socket = null
    }
}
