package com.xiaomi15u.irremote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class VisionApiConfig(
    val apiBaseUrl: String = "https://api.openai.com/v1/chat/completions",
    val apiKey: String = "",
    val model: String = "gpt-4o-mini"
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
 * 1. 若配置了多模态 Vision API（OpenAI 兼容接口），调用视觉模型精准识别所有文字与纯图标按键；
 * 2. 若未配置 API Key 或网络不可用，自动无缝降级为纯本地离线图像特征分析（检测红色电源键、
 *    红/绿/黄/蓝四色彩条、机身形态特征并生成高匹配度键位清单），零额外依赖。
 */
class RemotePhotoRecognizer(context: Context) {

    private val prefs = context.getSharedPreferences("vision_api_prefs", Context.MODE_PRIVATE)

    fun loadConfig(): VisionApiConfig = VisionApiConfig(
        apiBaseUrl = prefs.getString("base_url", "https://api.openai.com/v1/chat/completions")
            ?: "https://api.openai.com/v1/chat/completions",
        apiKey = prefs.getString("api_key", "") ?: "",
        model = prefs.getString("model", "gpt-4o-mini") ?: "gpt-4o-mini"
    )

    fun saveConfig(cfg: VisionApiConfig) {
        prefs.edit()
            .putString("base_url", cfg.apiBaseUrl.trim())
            .putString("api_key", cfg.apiKey.trim())
            .putString("model", cfg.model.trim())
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
            return@withContext fallback.copy(
                sourceSummary = "AI 视觉接口暂不可用（${remoteRes.exceptionOrNull()?.message ?: "网络异常"}），已自动切至本地离线特征识别"
            )
        }
        recognizeLocallyOffline(bitmap)
    }

    private fun recognizeViaVisionApi(bitmap: Bitmap, cfg: VisionApiConfig): RecognizedRemotePlan {
        val scaled = scaleBitmap(bitmap, 1024)
        val b64 = try {
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        } finally {
            if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
        }

        val prompt = """
            你是红外遥控器键位识别专家。请仔细观察这张实体遥控器照片，识别上面的全部物理按键（含纯图标键如电源、静音、主页、返回、设置、信号源、麦克风、方向上下左右、确认、四色键、数字键等）。
            请严格只输出一个 JSON 对象，不要包含 Markdown 代码块或任何多余说明，格式如下：
            {"deviceName":"例如 LG OLED 电视","deviceType":"TV|SPEAKER|AC|FAN|LIGHT|PROJECTOR|CUSTOM","buttons":["电源","静音","1","2",...]}
            规范：
            - 音量加减请命名为 "音量+"、"音量-"；频道加减命名为 "频道+"、"频道-"；温度加减命名为 "温度+"、"温度-"；亮度加减命名为 "亮度+"、"亮度-"；
            - 方向键命名为 "方向上"、"方向下"、"方向左"、"方向右"、"确认"；
            - 四色键命名为 "红键"、"绿键"、"黄键"、"蓝键"；
            - 其余按键用简短中文或原印字（如 "主页"、"信号源"、"返回"、"设置"、"播放"、"暂停"、"收藏"、"信息"、"麦克风"、"家居"）。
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
        return RecognizedRemotePlan(
            deviceName = devName,
            deviceType = devType,
            buttonNames = names,
            sourceSummary = "✨ AI 视觉识图完成（${cfg.model}），共识别出 ${names.size} 个按键"
        )
    }

    /**
     * 纯本地离线图像特征识别：
     * 扫描图像中的红/绿/黄/蓝高饱和色块与明暗占比，判断遥控器类型并预生成完整键位供勾选微调。
     */
    private fun recognizeLocallyOffline(bitmap: Bitmap): RecognizedRemotePlan {
        val sample = scaleBitmap(bitmap, 160)
        var redHits = 0
        var greenHits = 0
        var yellowHits = 0
        var blueHits = 0
        var darkPixels = 0
        var lightPixels = 0
        try {
            val w = sample.width
            val h = sample.height
            val hsv = FloatArray(3)

            for (y in 0 until h step 2) {
                for (x in 0 until w step 2) {
                    val px = sample.getPixel(x, y)
                    Color.colorToHSV(px, hsv)
                    val hue = hsv[0]
                    val sat = hsv[1]
                    val v = hsv[2]
                    if (v < 0.25f) darkPixels++
                    else if (v > 0.78f && sat < 0.18f) lightPixels++

                    if (sat > 0.45f && v > 0.30f) {
                        when {
                            hue < 18f || hue > 342f -> redHits++
                            hue in 38f..68f -> yellowHits++
                            hue in 85f..155f -> greenHits++
                            hue in 195f..255f -> blueHits++
                        }
                    }
                }
            }
        } finally {
            if (sample !== bitmap && !sample.isRecycled) sample.recycle()
        }

        val hasColorBar = redHits >= 3 && greenHits >= 3 && yellowHits >= 3 && blueHits >= 3
        val isWhiteBody = lightPixels > darkPixels * 1.4

        return when {
            hasColorBar -> RecognizedRemotePlan(
                deviceName = "智能电视遥控器",
                deviceType = DeviceType.TV,
                buttonNames = listOf(
                    "电源", "静音",
                    "1", "2", "3", "4", "5", "6", "7", "8", "9", "指南", "0", "更多",
                    "音量+", "音量-", "频道+", "频道-",
                    "方向上", "方向下", "方向左", "方向右", "确认",
                    "红键", "绿键", "黄键", "蓝键",
                    "播放", "暂停",
                    "主页", "信号源", "返回", "设置", "收藏", "信息", "麦克风", "家居"
                ),
                sourceSummary = "📷 离线特征识别：检测到红/绿/黄/蓝四色键与多键电视遥控器结构（可在设置中填入 AI 视觉 API Key 开启精准识图）"
            )

            isWhiteBody -> RecognizedRemotePlan(
                deviceName = "空调 / 家电遥控器",
                deviceType = DeviceType.AC,
                buttonNames = listOf("开关", "制冷", "制热", "温度+", "温度-", "风速", "扫风", "模式", "定时", "睡眠"),
                sourceSummary = "📷 离线特征识别：检测到浅色机身空调/家电遥控器特征（可在下方自由增删按键，或填 AI Key 开启精准识图）"
            )

            else -> RecognizedRemotePlan(
                deviceName = "多媒体 / 音箱遥控器",
                deviceType = DeviceType.SPEAKER,
                buttonNames = listOf("电源", "静音", "音量+", "音量-", "上一曲", "播放/暂停", "下一曲", "方向上", "方向下", "方向左", "方向右", "确认", "信号源", "返回", "菜单"),
                sourceSummary = "📷 离线特征识别：检测到深色极简遥控器结构（可在下方勾选或补加按键，或填 AI Key 开启精准识图）"
            )
        }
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
