package com.xiaomi15u.irremote

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class VisionApiConfig(
    val apiBaseUrl: String = "https://api.openai.com/v1/chat/completions",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini",
    val preserveOriginalText: Boolean = true
) {
    val isConfigured: Boolean get() = apiKey.isNotBlank() && apiBaseUrl.isNotBlank()
}

data class RecognizedRemotePlan(
    val deviceName: String,
    val deviceType: DeviceType,
    val buttonNames: List<String>,
    val sourceSummary: String
)

/**
 * 拍照 / 上传遥控器图片自动识别键位引擎（方案 A）：
 * 1. 若配置了多模态 Vision API（OpenAI 兼容接口），调用视觉模型 1:1 严格复刻真实按键与原印字；
 * 2. 若未配置 API Key 或网络不可用，自动切换为 ML Kit Bundled 端侧纯离线中英文 OCR（无需 GMS），
 *    真实读取遥控器上的实体印字并按物理位置排序，绝不套假模板或脑补不存在的按键。
 */
class RemotePhotoRecognizer(context: Context) {

    private val prefs = context.getSharedPreferences("vision_api_prefs", Context.MODE_PRIVATE)

    fun loadConfig(): VisionApiConfig = VisionApiConfig(
        apiBaseUrl = prefs.getString("base_url", "https://api.openai.com/v1/chat/completions")
            ?: "https://api.openai.com/v1/chat/completions",
        apiKey = prefs.getString("api_key", "") ?: "",
        model = prefs.getString("model", "gpt-4o-mini") ?: "gpt-4o-mini",
        preserveOriginalText = prefs.getBoolean("preserve_original_text", true)
    )

    fun saveConfig(cfg: VisionApiConfig) {
        prefs.edit()
            .putString("base_url", cfg.apiBaseUrl.trim())
            .putString("api_key", cfg.apiKey.trim())
            .putString("model", cfg.model.trim())
            .putBoolean("preserve_original_text", cfg.preserveOriginalText)
            .apply()
    }

    suspend fun recognize(bitmap: Bitmap): RecognizedRemotePlan = withContext(Dispatchers.IO) {
        val cfg = loadConfig()
        if (cfg.isConfigured) {
            val remoteRes = runCatching { recognizeViaVisionApi(bitmap, cfg) }
            remoteRes.exceptionOrNull()?.let { err ->
                if (err is CancellationException) throw err
            }
            if (remoteRes.isSuccess) {
                return@withContext remoteRes.getOrThrow()
            }
            val fallback = recognizeLocallyOffline(bitmap)
            val errReason = remoteRes.exceptionOrNull()?.message ?: "网络异常"
            return@withContext fallback.copy(
                sourceSummary = "AI 视觉接口暂不可用（$errReason），已自动切至离线 OCR：${fallback.sourceSummary}"
            )
        }
        recognizeLocallyOffline(bitmap)
    }

    private fun recognizeViaVisionApi(bitmap: Bitmap, cfg: VisionApiConfig): RecognizedRemotePlan {
        val scaled = scaleBitmap(bitmap, 1280)
        val baos = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)

        val namingRule = if (cfg.preserveOriginalText) {
            """
            - 【1:1 原印字严格复刻】：只要实体按键表面印有文字、英文缩写、数字或符号组合（如 "BT"、"OPT"、"COAX"、"AUX"、"LINE IN"、"BASS+"、"BASS-"、"TREBLE+"、"VOL+"、"MUTE"、"POWER"、"EQ"），必须严格按原样输出，严禁擅自翻译成中文或改写成其他词！
            - 仅当某个实体按键表面完全没有文字、只有纯图形图标时，才按图标含义给简短中文名（如电源符号→"电源"、静音喇叭→"静音"、播放/暂停符号→"播放/暂停"；仅当确实看到实体四向箭头键时才输出 "方向上"、"方向下"、"方向左"、"方向右"、"确认"）。
            """.trimIndent()
        } else {
            """
            - 可将常见英文按键印字转为简洁中文（如 POWER→"电源"、MUTE→"静音"、VOL+→"音量+"），专业信号源缩写可保留原样或简短中文；
            - 纯图形图标键按图标含义给简短中文名（仅当确实看到实体四向箭头键时才输出方向键）。
            """.trimIndent()
        }

        val prompt = """
            你是红外遥控器 1:1 键位复刻专家。请仔细观察这张实体遥控器照片，逐个识别照片中真实存在的物理按键。
            请严格只输出一个 JSON 对象，不要包含 Markdown 代码块或任何多余说明，格式如下：
            {"deviceName":"例如 漫步者音箱遥控器","deviceType":"TV|SPEAKER|AC|FAN|LIGHT|PROJECTOR|CUSTOM","buttons":["电源","BT","OPT",...]}
            必须严格遵守以下硬性规则：
            - 【严禁脑补】：绝对禁止编造照片中不存在的任何按键！如果照片里没有方向上下左右、没有数字键、没有四色键、没有频道键，就绝对不要输出！
            $namingRule
            - 【物理顺序】：严格按遥控器照片从上到下、从左到右的物理位置顺序输出 buttons 数组，不重复输出同一个按键。
        """.trimIndent()

        val contentArr = JSONArray()
            .put(JSONObject().put("type", "text").put("text", prompt))
            .put(
                JSONObject()
                    .put("type", "image_url")
                    .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$b64"))
            )
        val body = JSONObject()
            .put("model", cfg.model)
            .put("temperature", 0.1)
            .put(
                "messages",
                JSONArray().put(
                    JSONObject().put("role", "user").put("content", contentArr)
                )
            )

        val conn = (URL(cfg.apiBaseUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 35_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer ${cfg.apiKey}")
        }

        val respText = try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            text
        } finally {
            conn.disconnect()
        }

        val root = JSONObject(respText)
        val rawContent = root.getJSONArray("choices")
            .getJSONObject(0)
            .getJSONObject("message")
            .getString("content")
            .trim()
        val jsonText = extractJsonObject(rawContent)
        val parsed = JSONObject(jsonText)
        val devName = parsed.optString("deviceName").ifBlank { "拍照识别遥控器" }
        val devType = DeviceType.fromName(parsed.optString("deviceType"))
        val btnArr = parsed.optJSONArray("buttons") ?: JSONArray()
        val names = buildList {
            for (i in 0 until btnArr.length()) {
                val n = btnArr.optString(i).trim()
                if (n.isNotEmpty() && n !in this) add(n)
            }
        }
        if (names.isEmpty()) throw IllegalStateException("未识别出按键")
        val modeLabel = if (cfg.preserveOriginalText) "1:1 原印字模式" else "中文语义模式"
        return RecognizedRemotePlan(
            deviceName = devName,
            deviceType = devType,
            buttonNames = names,
            sourceSummary = "✨ AI 视觉识图完成（${cfg.model} · $modeLabel），共识别出 ${names.size} 个按键"
        )
    }

    /**
     * 纯本地端侧离线中英文 OCR（ML Kit Bundled，无需 Google Play Services）：
     * 真实识别遥控器实体印字，按从上到下、从左到右物理排布输出，绝不套用假模板。
     */
    private suspend fun recognizeLocallyOffline(bitmap: Bitmap): RecognizedRemotePlan {
        val scaled = scaleBitmap(bitmap, 1600)
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        val image = try {
            InputImage.fromBitmap(scaled, 0)
        } catch (err: Throwable) {
            recognizer.close()
            throw err
        }
        val visionText = suspendCancellableCoroutine<Text> { cont ->
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { err ->
                    if (cont.isActive) cont.resumeWithException(err)
                }
                .addOnCanceledListener {
                    if (cont.isActive) cont.cancel()
                }
                .addOnCompleteListener {
                    recognizer.close()
                }
        }

        val tokenBoxes = buildList {
            for (block in visionText.textBlocks) {
                for (line in block.lines) {
                    val elementBoxes = line.elements.mapNotNull { el ->
                        val rect = el.boundingBox ?: return@mapNotNull null
                        val txt = el.text.trim()
                        if (txt.isEmpty()) return@mapNotNull null
                        OcrTokenBox(txt, rect.left, rect.top, rect.right, rect.bottom)
                    }
                    if (elementBoxes.isNotEmpty()) {
                        addAll(OcrButtonPostProcessor.mergeLineElements(elementBoxes))
                    } else {
                        val rect = line.boundingBox ?: continue
                        val txt = line.text.trim()
                        if (txt.isNotEmpty()) {
                            add(OcrTokenBox(txt, rect.left, rect.top, rect.right, rect.bottom))
                        }
                    }
                }
            }
        }

        val extracted = OcrButtonPostProcessor.extractButtons(tokenBoxes)
        if (extracted.buttons.isEmpty()) {
            return RecognizedRemotePlan(
                deviceName = extracted.inferredName,
                deviceType = extracted.inferredType,
                buttonNames = emptyList(),
                sourceSummary = "📷 离线 OCR 未检测到清晰印字（可能为纯图标键或照片反光模糊），可在下方快捷补纯图标键或手动添加，或配置 AI 视觉 API 识别纯图标"
            )
        }

        return RecognizedRemotePlan(
            deviceName = extracted.inferredName,
            deviceType = extracted.inferredType,
            buttonNames = extracted.buttons,
            sourceSummary = "📷 离线 OCR 已 1:1 提取 ${extracted.buttons.size} 个原始印字按键（按物理顺序排列；纯图标键可在下方一键补齐）"
        )
    }

    private fun scaleBitmap(src: Bitmap, maxEdge: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxEdge) return src
        val ratio = maxEdge.toFloat() / longest.toFloat()
        return Bitmap.createScaledBitmap(
            src,
            (src.width * ratio).toInt().coerceAtLeast(1),
            (src.height * ratio).toInt().coerceAtLeast(1),
            true
        )
    }

    private fun extractJsonObject(raw: String): String {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start >= 0 && end > start) return raw.substring(start, end + 1)
        return raw
    }
}
