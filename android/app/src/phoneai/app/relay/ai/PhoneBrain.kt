package app.relay.ai

import android.content.Context
import com.google.mlkit.common.MlKit
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerationConfig
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ModelConfig
import com.google.mlkit.genai.prompt.ModelPreference
import com.google.mlkit.genai.prompt.ModelReleaseStage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Gemini Nano, the model that comes with Android on some phones (AICore). It is shared by all apps and costs no space of ours.
 * Google's library for it is not open source, so a build can leave it out: see `phoneAi` in gradle.properties.
 */
private class PhoneBrain(override val id: String, private val stage: Int, private val preference: Int) : Own {
    private val fast = preference == ModelPreference.FAST
    private var model: GenerativeModel? = null
    private fun model() = model ?: Generation.getClient(GenerationConfig.Builder().apply { modelConfig = ModelConfig.Builder().apply { releaseStage = stage; preference = this@PhoneBrain.preference }.build() }.build()).also { model = it }
    override var name = "Gemini Nano" + (if (fast) ", fast" else "") + if (stage == ModelReleaseStage.PREVIEW) " (preview)" else ""
        private set
    override var reach = 6_000
        private set

    override suspend fun status(): Own.Status = try {
        when (model().checkStatus()) {
            FeatureStatus.AVAILABLE -> { learn(); Own.Status.Ready }
            FeatureStatus.UNAVAILABLE -> Own.Status.No(0)
            else -> { learn(); Own.Status.Can }
        }
    } catch (x: GenAiException) { Own.Status.No(x.errorCode) }

    /** Which one it is, in Google's words "nano-v4-fast", and how much it can read. */
    private suspend fun learn() {
        runCatching { model().getBaseModelName() }.getOrNull()?.let { nanoName(it) }?.let { name = it + if (stage == ModelReleaseStage.PREVIEW) " (preview)" else "" }
        runCatching { model().getTokenLimit() }.getOrNull()?.let { reach = (it * 2).coerceIn(4_000, 16_000) } // Tamil needs about two letters for a token
    }

    override fun download(): Flow<Float> = flow {
        var all = 0L
        model().download().collect { s ->
            when (s) {
                is DownloadStatus.DownloadStarted -> { all = s.bytesToDownload; emit(0f) }
                is DownloadStatus.DownloadProgress -> emit(if (all > 0) (s.totalBytesDownloaded.toFloat() / all).coerceIn(0f, 1f) else 0f)
                is DownloadStatus.DownloadFailed -> throw s.e
                else -> emit(1f)
            }
        }
    }

    override fun ask(rules: String, text: String): Flow<String> = flow {
        var all = ""
        for (round in 0..3) try {
            model().generateContentStream("$rules\n\n$text").collect { r -> all += r.candidates.firstOrNull()?.text.orEmpty(); emit(all) }
            return@flow
        } catch (x: GenAiException) {
            // One model serves all apps of the phone: when it is busy, waiting a little is all it takes.
            if (x.errorCode != GenAiException.ErrorCode.BUSY || all.isNotEmpty() || round == 3) throw Own.Refused(why(x.errorCode), x)
            delay((x.retryDelay?.toMillis() ?: (1_000L shl round)).coerceIn(500, 8_000))
        }
    }

    private fun why(code: Int) = when (code) {
        GenAiException.ErrorCode.BUSY -> Own.Why.BUSY
        GenAiException.ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> Own.Why.REST
        GenAiException.ErrorCode.BACKGROUND_USE_BLOCKED -> Own.Why.HIDDEN
        GenAiException.ErrorCode.REQUEST_TOO_LARGE -> Own.Why.LONG
        GenAiException.ErrorCode.NOT_AVAILABLE, GenAiException.ErrorCode.FEATURE_NOT_FOUND, GenAiException.ErrorCode.NEEDS_SYSTEM_UPDATE, GenAiException.ErrorCode.AICORE_INCOMPATIBLE -> Own.Why.GONE
        else -> Own.Why.OTHER
    }

    override fun close() { model?.close(); model = null }
}

/** All versions Android may offer, the best first. The library starts only here, when the assistant is on: its own starter would run with every start of the app. */
fun phoneBrains(c: Context): List<Own> {
    MlKit.initialize(c)
    return listOf(
        PhoneBrain("phone", ModelReleaseStage.STABLE, ModelPreference.FULL), PhoneBrain("phone-preview", ModelReleaseStage.PREVIEW, ModelPreference.FULL),
        PhoneBrain("phone-fast", ModelReleaseStage.STABLE, ModelPreference.FAST), PhoneBrain("phone-preview-fast", ModelReleaseStage.PREVIEW, ModelPreference.FAST),
    )
}
