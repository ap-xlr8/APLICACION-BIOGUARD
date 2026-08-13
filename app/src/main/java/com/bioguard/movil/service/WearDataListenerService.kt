package com.bioguard.movil.service

import android.content.Context
import android.util.Log
import com.bioguard.movil.data.local.BioGuardDatabase
import com.bioguard.movil.data.local.PendingDataDao
import com.bioguard.movil.data.local.PendingReadingEntity
import com.bioguard.movil.network.CrearAlertaRequest
import com.bioguard.movil.network.CrearEventoRequest
import com.bioguard.movil.network.HeartbeatRequest
import com.bioguard.movil.network.LecturaSensorRequest
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch
import java.nio.charset.StandardCharsets

/**
 * WearableListenerService que recibe mensajes del reloj incluso cuando la app
 * no está en primer plano. Actúa como respaldo del listener programático
 * de WearableConnector para mayor resiliencia.
 */
class WearDataListenerService : WearableListenerService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()

    companion object {
        private const val TAG = "WearDataListener"
    }

    private val db by lazy { BioGuardDatabase.getInstance(applicationContext) }
    private val pendingDao by lazy { db.pendingDataDao() }
    private val userPrefs by lazy { com.bioguard.movil.datastore.UserPreferences(applicationContext) }

    override fun onMessageReceived(event: MessageEvent) {
        super.onMessageReceived(event)
        if (com.bioguard.movil.BuildConfig.DEBUG) {
            Log.d(TAG, "Mensaje recibido del reloj: path=${event.path}")
        }

        serviceScope.launch {
            try {
                val pairedNodeId = userPrefs.deviceNodeId.firstOrNull()
                if (!pairedNodeId.isNullOrBlank() && event.sourceNodeId != pairedNodeId) {
                    Log.w(TAG, "Mensaje ignorado: nodo emisor no coincide con dispositivo emparejado")
                    return@launch
                }

                val jsonString = String(event.data, StandardCharsets.UTF_8)

                when (event.path) {
                    "/sensors/readings" -> {
                        handleReading(jsonString, event.path)
                    }
                    "/sensors/events" -> {
                        handleEvent(jsonString)
                    }
                    "/sensors/alerts" -> {
                        handleAlert(jsonString)
                    }
                    "/sensors/heartbeat", "/bioguard/heartbeat" -> {
                        handleHeartbeat(jsonString)
                    }
                    else -> {
                        if (event.path.startsWith("/bioguard/telemetry/")) {
                            handleReading(jsonString, event.path)
                            sendAck(event.path, event.sourceNodeId)
                        } else {
                            if (com.bioguard.movil.BuildConfig.DEBUG) {
                                Log.w(TAG, "Path no manejado: ${event.path}")
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (com.bioguard.movil.BuildConfig.DEBUG) {
                    Log.e(TAG, "Error procesando mensaje del reloj: ${e.message}")
                }
            }
        }
    }

    private suspend fun handleReading(json: String, path: String?) {
        val request = gson.fromJson(json, LecturaSensorRequest::class.java)
        if (request.pulsoBpm <= 0.0) {
            if (com.bioguard.movil.BuildConfig.DEBUG) {
                Log.w(TAG, "Lectura rechazada: BPM inválido")
            }
            return
        }
        val sourceId = request.sourceMessageId ?: System.currentTimeMillis().toString()
        val entity = PendingReadingEntity(
            sourceMessageId = sourceId,
            pulsoBpm = request.pulsoBpm,
            temperaturaC = request.temperaturaC,
            sudoracionGsr = request.sudoracionGsr,
            hrv = request.hrv ?: 0.0,
            spo2 = request.spo2 ?: 0.0,
            pasos = request.pasos ?: 0,
            timestamp = request.timestamp
        )
        pendingDao.insertReading(entity)
        if (com.bioguard.movil.BuildConfig.DEBUG) {
            Log.d(TAG, "Lectura guardada en cola pendiente")
        }
    }

    private suspend fun handleEvent(json: String) {
        data class WatchEventDto(
            val nivelRiesgo: String,
            val probabilidadMl: Double?,
            val tipoEvento: String,
            val descripcion: String
        )
        val dto = gson.fromJson(json, WatchEventDto::class.java)
        if (com.bioguard.movil.BuildConfig.DEBUG) {
            Log.d(TAG, "Evento del reloj procesado: ${dto.tipoEvento}")
        }
    }

    private suspend fun handleAlert(json: String) {
        data class WatchAlertDto(
            val tipoAlerta: String,
            val mensaje: String,
            val nivelRiesgo: String
        )
        val dto = gson.fromJson(json, WatchAlertDto::class.java)
        if (com.bioguard.movil.BuildConfig.DEBUG) {
            Log.w(TAG, "Alerta del reloj procesada: ${dto.tipoAlerta}")
        }
    }

    private suspend fun handleHeartbeat(json: String) {
        val request = gson.fromJson(json, HeartbeatRequest::class.java)
        if (com.bioguard.movil.BuildConfig.DEBUG) {
            Log.d(TAG, "Heartbeat del reloj procesado")
        }
    }

    private suspend fun sendAck(ackPath: String, sourceNodeId: String) {
        try {
            val ackJson = gson.toJson(mapOf("ackPath" to ackPath))
            Wearable.getMessageClient(applicationContext)
                .sendMessage(sourceNodeId, "/bioguard/ack", ackJson.toByteArray(Charsets.UTF_8))
                .addOnSuccessListener {
                    Log.d(TAG, "ACK enviado al reloj: $ackPath")
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "Error enviando ACK: ${e.message}")
                }
        } catch (e: Exception) {
            Log.w(TAG, "Error enviando ACK: ${e.message}")
        }
    }
}
