// SPDX-License-Identifier: GPL-3.0-or-later
package org.openbuds.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.openbuds.protocol.LinkTransport
import java.io.IOException
import java.util.UUID

/**
 * Android BLE GATT implementation of [LinkTransport] for chipsets using GATT Write + Notify
 * (e.g., JieLi RCSP `0xAE00`, Bluetrum ABMate `0xFDB3`, JBL H-AA).
 */
class BleGattTransport(
    private val context: Context,
    private val device: BluetoothDevice,
    private val serviceUuid: String,
    private val writeCharUuid: String,
    private val notifyCharUuid: String,
    private val desiredMtu: Int = 247,
) : LinkTransport {

    @Volatile
    private var gatt: BluetoothGatt? = null
    @Volatile
    private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile
    private var negotiatedMtu: Int = 23
    private val incoming = Channel<ByteArray>(Channel.BUFFERED)
    private val writeMutex = Mutex()
    @Volatile
    private var pendingWriteAck: CompletableDeferred<Int>? = null

    @SuppressLint("MissingPermission")
    override suspend fun connect() {
        val ready = CompletableDeferred<Unit>()
        val targetSvc = UUID.fromString(serviceUuid)
        val targetWrite = UUID.fromString(writeCharUuid)
        val targetNotify = UUID.fromString(notifyCharUuid)

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    if (!g.requestMtu(desiredMtu)) {
                        if (!g.discoverServices()) {
                            ready.completeExceptionally(IOException("Failed to start GATT service discovery"))
                        }
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                    val err = IOException("GATT link closed (status=$status, state=$newState)")
                    if (!ready.isCompleted) ready.completeExceptionally(err)
                    pendingWriteAck?.completeExceptionally(err)
                    pendingWriteAck = null
                    incoming.close()
                }
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS && mtu >= 23) {
                    negotiatedMtu = mtu
                }
                if (!g.discoverServices()) {
                    ready.completeExceptionally(IOException("Failed to start GATT service discovery after MTU ($mtu)"))
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    ready.completeExceptionally(IOException("GATT service discovery failed ($status)"))
                    return
                }
                val svc = g.getService(targetSvc)
                val wChar = svc?.getCharacteristic(targetWrite)
                val nChar = svc?.getCharacteristic(targetNotify)
                if (wChar == null || nChar == null) {
                    ready.completeExceptionally(IOException("Required GATT service $serviceUuid unavailable"))
                    return
                }
                writeChar = wChar
                g.setCharacteristicNotification(nChar, true)
                val cccd = nChar.getDescriptor(CCCD_UUID)
                if (cccd != null) {
                    val ok = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        @Suppress("DEPRECATION")
                        g.writeDescriptor(cccd)
                    }
                    if (!ok) {
                        ready.completeExceptionally(IOException("Failed to enqueue CCCD write"))
                    }
                } else {
                    ready.complete(Unit)
                }
            }

            override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    ready.complete(Unit)
                } else {
                    ready.completeExceptionally(IOException("CCCD subscribe failed ($status)"))
                }
            }

            @Deprecated("Deprecated in Java")
            @Suppress("DEPRECATION")
            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                characteristic.value?.let { incoming.trySend(it.copyOf()) }
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                incoming.trySend(value.copyOf())
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                if (characteristic.uuid != writeChar?.uuid) return
                val ack = pendingWriteAck
                pendingWriteAck = null
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    ack?.complete(status)
                } else {
                    ack?.completeExceptionally(IOException("GATT characteristic write failed (status=$status)"))
                }
            }
        }

        val instance = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
            ?: throw IOException("connectGatt returned null")
        gatt = instance
        try {
            withTimeout(9_000L) {
                ready.await()
            }
        } catch (t: TimeoutCancellationException) {
            close()
            throw IOException("GATT connection timed out", t)
        } catch (t: Throwable) {
            close()
            throw t
        }
    }

    @SuppressLint("MissingPermission")
    override suspend fun write(data: ByteArray) = writeMutex.withLock {
        val g = gatt ?: throw IOException("GATT disconnected")
        val ch = writeChar ?: throw IOException("Write characteristic unavailable")
        val writeType = if ((ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        val maxChunk = (negotiatedMtu - 3).coerceAtLeast(20)
        var offset = 0
        while (offset < data.size || (offset == 0 && data.isEmpty())) {
            val end = minOf(offset + maxChunk, data.size)
            val chunk = if (offset == 0 && end == data.size) data else data.copyOfRange(offset, end)
            val ack = CompletableDeferred<Int>()
            pendingWriteAck = ack
            val queued = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, chunk, writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                ch.writeType = writeType
                @Suppress("DEPRECATION")
                ch.value = chunk
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
            if (!queued) {
                if (pendingWriteAck === ack) pendingWriteAck = null
                throw IOException("Failed to enqueue GATT write")
            }
            try {
                withTimeout(4_000L) { ack.await() }
            } catch (t: TimeoutCancellationException) {
                if (pendingWriteAck === ack) pendingWriteAck = null
                throw IOException("GATT write timed out", t)
            }
            if (data.isEmpty()) break
            offset = end
        }
        Unit
    }

    override fun reads(): Flow<ByteArray> = incoming.receiveAsFlow()

    @SuppressLint("MissingPermission")
    override fun close() {
        val err = IOException("GATT transport closed")
        pendingWriteAck?.completeExceptionally(err)
        pendingWriteAck = null
        incoming.close()
        val g = gatt
        gatt = null
        writeChar = null
        runCatching { g?.disconnect() }
        runCatching { g?.close() }
    }

    companion object {
        private val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
