package com.example.domain

import com.example.data.local.VaultSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt
import kotlin.math.sqrt

object RavRagEngine {
    private data class RavDoc(
        val docId: String,
        val section: String,
        val page: Int,
        val content: String,
        val keywords: Set<String>,
    )

    private val corpus = listOf(
        RavDoc(
            docId = "RAV-107",
            section = "RAV 107.15 / Operaciones UAS",
            page = 14,
            content = "Ninguna aeronave pilotada a distancia (RPA/UAS) podrá operar por encima de 400 pies AGL (120 m) ni dentro de un radio de 5 NM de aeródromos controlados como Maiquetía (SVMI) o La Chinita (SVMC) sin autorización expresa INAC y coordinación ATC.",
            keywords = setOf("uas", "dron", "rpa", "400", "120", "agl", "ctr", "svmi", "svmc", "inac", "geofence", "107"),
        ),
        RavDoc(
            docId = "RAV-91",
            section = "RAV 91.113 / Separación y Derecho de Paso",
            page = 38,
            content = "Toda aeronave no tripulada cederá el paso a aeronaves tripuladas. En el FIR Maiquetía la separación radar estándar en ruta es de 5 NM horizontales o 1000 pies verticales (RVSM entre FL290 y FL410).",
            keywords = setOf("separacion", "stca", "conflicto", "5nm", "1000", "rvsm", "maiquetia", "91", "derecho"),
        ),
        RavDoc(
            docId = "RAV-43",
            section = "RAV 43.09 / Control CAMO y TBO",
            page = 21,
            content = "La organización CAMO debe mantener registro continuo de horas de vuelo, ciclos de presurización/aterrizaje y cumplimiento de TBO y Directivas de Aeronavegabilidad (AD) antes de emitir conformidad.",
            keywords = setOf("camo", "mantenimiento", "tbo", "horas", "ciclos", "43", "ad", "aeronavegabilidad", "pt6a"),
        ),
        RavDoc(
            docId = "RAV-145",
            section = "RAV 145.35 / Inspección NDT y Visión",
            page = 47,
            content = "Las inspecciones visuales asistidas por UAS sobre grietas en fuselaje, remaches y superficies de control deben registrar severidad y ser validadas por personal licenciado TMA/OMA RAV 145.",
            keywords = setOf("ndt", "grieta", "fuselaje", "inspeccion", "vision", "145", "oma", "tma"),
        ),
        RavDoc(
            docId = "AIP-VEN-SVMI",
            section = "AIP AD 2-SVMI / MVA El Ávila",
            page = 6,
            content = "Al sur de la pista 10/28 de Maiquetía (SVMI) se eleva el Macizo del Ávila (9072 ft MSL). Toda vectorización de escape STCA+ hacia el sector sur requiere MVA mínima de 10500 ft MSL o desvío hacia el sector norte (Mar Caribe, MVA 2500 ft).",
            keywords = setOf("svmi", "maiquetia", "mva", "avila", "terreno", "escape", "vector", "topografia", "pista"),
        ),
        RavDoc(
            docId = "OACI-DOC4444",
            section = "Doc 4444 / 4D-TFM y CPDLC",
            page = 112,
            content = "Los mensajes DCL/CPDLC (ACL, POS, LEVEL_CHANGE) reducen la saturación de frecuencia VHF. Las trayectorias 4D-TFM integran METAR/TAF para calcular CTOT y descensos continuos CDO.",
            keywords = setOf("cpdlc", "dcl", "tfm", "cdo", "ctot", "metar", "taf", "vhf", "atc"),
        ),
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    fun retrieve(query: String, topK: Int = 3): List<RavCitation> {
        val tokens = query.lowercase()
            .split(Regex("[^a-z0-9áéíóúñ]+"))
            .filter { it.length >= 2 }
            .toSet()
        if (tokens.isEmpty()) return emptyList()

        return corpus.mapNotNull { doc ->
            val docTokens = (doc.content.lowercase().split(Regex("[^a-z0-9áéíóúñ]+")) + doc.keywords).toSet()
            val overlap = tokens.intersect(docTokens).size.toDouble()
            if (overlap == 0.0) return@mapNotNull null
            val score = ((overlap / sqrt(tokens.size.toDouble())) * 100.0).roundToInt() / 100.0
            RavCitation(doc.docId, doc.section, doc.page, doc.content, score)
        }.sortedByDescending { it.score }.take(topK)
    }

    suspend fun askCopilot(query: String, vault: VaultSettings): CopilotExchange {
        val citations = retrieve(query, 3)
        val context = if (citations.isEmpty()) {
            "Sin fragmentos coincidentes en corpus local RAV."
        } else {
            citations.joinToString("\n") { "[${it.docId} | ${it.section} | p.${it.page}] ${it.snippet}" }
        }

        if (vault.isKeyConfigured) {
            val remoteReply = tryRemoteCompletion(query, context, vault)
            if (remoteReply != null) {
                return CopilotExchange(
                    id = "RAG-${System.currentTimeMillis()}",
                    query = query,
                    answer = remoteReply,
                    citations = citations,
                    modeLabel = "LIVE ENDPOINT (${vault.model})",
                )
            }
        }

        val offlineText = if (citations.isEmpty()) {
            "No se hallaron artículos exactos para '$query'. Intente términos como RAV 107, SVMI MVA, CAMO TBO, CPDLC o NDT."
        } else {
            val lead = citations.first()
            "Según ${lead.docId} (${lead.section}, pág. ${lead.page}): ${lead.snippet}"
        }
        return CopilotExchange(
            id = "RAG-${System.currentTimeMillis()}",
            query = query,
            answer = offlineText,
            citations = citations,
            modeLabel = "OFFLINE HEURÍSTICO LOCAL",
        )
    }

    suspend fun testVaultConnection(vault: VaultSettings): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (!vault.isKeyConfigured) {
            return@withContext true to "Sin API Key: AI Vault operando en modo Offline Heurístico Local-First."
        }
        val url = "${vault.endpointUrl.trimEnd('/')}/models"
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${vault.apiKey.trim()}")
            .get()
            .build()
        try {
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    true to "Conexión verificada con ${vault.endpointUrl} (HTTP ${resp.code})."
                } else {
                    false to "Endpoint respondió HTTP ${resp.code} — fallback offline activo."
                }
            }
        } catch (e: Exception) {
            false to "Sin conectividad (${e.javaClass.simpleName}) — fallback offline activo."
        }
    }

    private suspend fun tryRemoteCompletion(
        query: String,
        context: String,
        vault: VaultSettings,
    ): String? = withContext(Dispatchers.IO) {
        val url = "${vault.endpointUrl.trimEnd('/')}/chat/completions"
        val bodyJson = JSONObject().apply {
            put("model", vault.model)
            put("max_tokens", 240)
            put(
                "messages",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("role", "system")
                            put("content", "Eres Copiloto Normativo RAV/OACI para aviación venezolana. Cita siempre los artículos proporcionados.")
                        },
                    )
                    put(
                        JSONObject().apply {
                            put("role", "user")
                            put("content", "Consulta: $query\n\nFuentes RAV:\n$context")
                        },
                    )
                },
            )
        }
        val request = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer ${vault.apiKey.trim()}")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()
        try {
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                val raw = resp.body?.string() ?: return@withContext null
                val parsed = JSONObject(raw)
                parsed.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.takeIf { it.isNotBlank() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
