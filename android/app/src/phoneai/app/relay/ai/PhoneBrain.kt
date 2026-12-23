package app.relay.ai

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/**
 * The model that comes with Android on some phones (AICore). It is shared by all apps and costs no space.
 * Google's library for it is not open source, so a build can leave it out: see `phoneAi` in gradle.properties.
 */
class PhoneBrain : Brain {
    private val model = Generation.getClient()
    override val name = "Built into this phone"
    override val reach = 6_000

    suspend fun status(): Own = when (try { model.checkStatus() } catch (_: Exception) { FeatureStatus.UNAVAILABLE }) { FeatureStatus.AVAILABLE -> Own.YES; FeatureStatus.UNAVAILABLE -> Own.NO; else -> Own.CAN }

    fun download(): Flow<Long> = model.download().map { if (it is DownloadStatus.DownloadProgress) it.totalBytesDownloaded else if (it is DownloadStatus.DownloadFailed) throw it.e else 0L }

    override fun ask(rules: String, text: String): Flow<String> = flow {
        var all = ""
        model.generateContentStream("$rules\n\n$text").collect { r -> all += r.candidates.firstOrNull()?.text.orEmpty(); emit(all) }
    }

    override fun close() = model.close()
}
