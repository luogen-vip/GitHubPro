package com.luogen.ghpro.data

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 用户自己的翻译接口。可选官方预设（只填密钥）或完全自定义：
 * 地址、请求体、请求头按占位符替换 —— {text} 原文（地址里自动 URL 编码、请求体里自动 JSON 转义）、
 * {text_raw} 原文不转义、{text_enc} 原文 URL 编码、{target} 目标语言码、{target_upper} 大写目标码、
 * {source} 源语言码、{key1} {key2} 两个密钥。
 * 响应按「响应字段」的点号路径取值，留空则整段当译文。
 */
data class CustomEngine(
    val id: String = "",
    val name: String = "",
    val preset: String = "custom",
    val url: String = "",
    val method: String = "GET",
    val body: String = "",
    val headers: String = "",
    val path: String = "",
    val key1: String = "",
    val key2: String = "",
    val enabled: Boolean = true,
    val lastMs: Long = 0L,
    val lastOk: Boolean = false
)

/** 预设：选中后把地址/方式/请求体/请求头/取值路径一次填好，用户只补密钥。 */
data class EnginePreset(
    val id: String,
    val label: String,
    val key1Label: String = "",
    val key2Label: String = "",
    val url: String = "",
    val method: String = "GET",
    val body: String = "",
    val headers: String = "",
    val path: String = ""
)

object EngineStore {
    private const val UA = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"

    val presets: List<EnginePreset> = listOf(
        EnginePreset(
            "google", "Google Cloud", "API key",
            url = "https://translation.googleapis.com/language/translate/v2?key={key1}&q={text}&target={target}&format=text",
            path = "data.translations[0].translatedText"
        ),
        EnginePreset(
            "azure", "Azure AI Translator", "订阅密钥", "区域，如 eastasia",
            method = "POST",
            url = "https://api.cognitive.microsofttranslator.com/translate?api-version=3.0&to={target}",
            headers = "Ocp-Apim-Subscription-Key: {key1}\nOcp-Apim-Subscription-Region: {key2}\nContent-Type: application/json",
            body = "[{\"Text\":\"{text}\"}]",
            path = "[0].translations[0].text"
        ),
        EnginePreset(
            "deepl", "DeepL", "Auth Key", "付费版填 1",
            method = "POST",
            url = "https://api-free.deepl.com/v2/translate",
            headers = "Authorization: DeepL-Auth-Key {key1}\nContent-Type: application/json",
            body = "{\"text\":[\"{text}\"],\"target_lang\":\"{target_upper}\"}",
            path = "translations[0].text"
        ),
        EnginePreset(
            "baidu", "百度翻译", "APP ID", "密钥",
            url = "https://fanyi-api.baidu.com/api/trans/vip/translate"
        ),
        EnginePreset(
            "volc", "火山翻译", "AccessKey", "SecretKey",
            url = "https://translate.volcengineapi.com/?Action=TranslateText&Version=2020-06-01"
        ),
        EnginePreset(
            "amazon", "Amazon Translate", "AccessKey", "SecretKey，区域如 us-east-1",
            url = "https://translate.us-east-1.amazonaws.com/"
        ),
        EnginePreset(
            "libretranslate", "LibreTranslate", "api_key（自建可空）", "实例地址，如 https://libretranslate.com",
            method = "POST",
            url = "{key2}/translate",
            headers = "Content-Type: application/json",
            body = "{\"q\":\"{text}\",\"source\":\"auto\",\"target\":\"{target}\",\"format\":\"text\",\"api_key\":\"{key1}\"}",
            path = "translatedText"
        ),
        EnginePreset(
            "yandex", "Yandex Translate", "API key", "folderId",
            method = "POST",
            url = "https://translate.api.cloud.yandex.net/translate/v2/translate",
            headers = "Authorization: Api-Key {key1}\nContent-Type: application/json",
            body = "{\"texts\":[\"{text}\"],\"targetLanguageCode\":\"{target}\",\"folderId\":\"{key2}\"}",
            path = "translations[0].text"
        ),
        EnginePreset(
            "papago", "Naver Papago", "Client ID", "Client Secret",
            method = "POST",
            url = "https://openapi.naver.com/v1/papago/n2mt",
            headers = "X-Naver-Client-Id: {key1}\nX-Naver-Client-Secret: {key2}\nContent-Type: application/x-www-form-urlencoded",
            body = "source={source}&target={target}&text={text_enc}",
            path = "message.result.translatedText"
        )
    )

    fun preset(id: String): EnginePreset? = presets.firstOrNull { it.id == id }

    /** 按预设把一条记录填成可直接用的模板。 */
    fun applyPreset(e: CustomEngine, id: String): CustomEngine {
        val p = preset(id) ?: return e
        return e.copy(
            preset = id,
            name = p.label,   // 切换厂商后名称必须是这一家的，不能沿用上一家的名字
            url = p.url,
            method = p.method,
            body = p.body,
            headers = p.headers,
            path = p.path
        )
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    fun list(): MutableList<CustomEngine> {
        val raw = Cfg.customEnginesRaw()
        if (raw.isBlank()) return mutableListOf()
        return try {
            JsonParser.parseString(raw).asJsonArray.mapNotNull { el ->
                runCatching {
                    val o = el.asJsonObject
                    CustomEngine(
                        id = o.get("id")?.asString.orEmpty(),
                        name = o.get("name")?.asString.orEmpty(),
                        preset = o.get("preset")?.asString?.takeIf { it.isNotBlank() } ?: "custom",
                        url = o.get("url")?.asString.orEmpty(),
                        method = o.get("method")?.asString?.takeIf { it.isNotBlank() } ?: "GET",
                        body = o.get("body")?.asString.orEmpty(),
                        headers = o.get("headers")?.asString.orEmpty(),
                        path = o.get("path")?.asString.orEmpty(),
                        key1 = o.get("key1")?.asString.orEmpty(),
                        key2 = o.get("key2")?.asString.orEmpty(),
                        enabled = o.get("enabled")?.asBoolean ?: true,
                        lastMs = o.get("lastMs")?.asLong ?: 0L,
                        lastOk = o.get("lastOk")?.asBoolean ?: false
                    )
                }.getOrNull()
            }.toMutableList()
        } catch (e: Exception) { mutableListOf() }
    }

    fun save(items: List<CustomEngine>) {
        val arr = JsonArray()
        items.forEach { e ->
            arr.add(JsonObject().apply {
                addProperty("id", e.id)
                addProperty("name", e.name)
                addProperty("preset", e.preset)
                addProperty("url", e.url)
                addProperty("method", e.method)
                addProperty("body", e.body)
                addProperty("headers", e.headers)
                addProperty("path", e.path)
                addProperty("key1", e.key1)
                addProperty("key2", e.key2)
                addProperty("enabled", e.enabled)
                addProperty("lastMs", e.lastMs)
                addProperty("lastOk", e.lastOk)
            })
        }
        Cfg.setCustomEnginesRaw(arr.toString())
        invalidate()
    }

    // 长文并发分很多块，每块都读一遍配置太浪费；3 秒内复用同一份。
    private var cacheAt = 0L
    private var cacheList: List<CustomEngine> = emptyList()

    /**
     * 启用中的接口，快的排前面：测过且成功的按耗时从低到高，
     * 没测过的排在测过的后面（还没有数据，不能插到已验证最快的前面）。
     */
    fun enabled(): List<CustomEngine> {
        val now = System.currentTimeMillis()
        if (now - cacheAt < 3_000L) return cacheList
        cacheList = list().filter { it.enabled && it.url.isNotBlank() }
            .sortedWith(
                compareBy<CustomEngine> { if (it.lastOk && it.lastMs > 0) 0 else 1 }
                    .thenBy { if (it.lastOk) it.lastMs else Long.MAX_VALUE }
            )
        cacheAt = now
        return cacheList
    }

    fun invalidate() { cacheAt = 0L; cacheList = emptyList() }

    fun newId(): String = UUID.randomUUID().toString().take(8)

    private fun urlEnc(s: String): String = try {
        URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    } catch (e: Exception) { s }

    private fun jsonEsc(s: String): String = try {
        Gson().toJson(s).removeSurrounding("\"")
    } catch (e: Exception) { s }

    private fun fill(
        tpl: String, text: String, target: String, source: String,
        key1: String, key2: String, inUrl: Boolean
    ): String =
        tpl.replace("{text_enc}", urlEnc(text))
            .replace("{text_raw}", if (inUrl) urlEnc(text) else text)
            .replace("{text}", if (inUrl) urlEnc(text) else jsonEsc(text))
            .replace("{target_upper}", target.uppercase(Locale.US).replace("-", "_"))
            .replace("{target}", target)
            .replace("{source}", source)
            .replace("{key1}", key1)
            .replace("{key2}", key2)

    private fun Request.Builder.headers(
        raw: String, text: String, target: String, source: String, k1: String, k2: String
    ): Request.Builder {
        raw.split('\n').map { it.trim() }.filter { it.isNotEmpty() }.forEach { line ->
            val i = line.indexOf(':')
            if (i > 0) header(line.substring(0, i).trim(), fill(line.substring(i + 1).trim(), text, target, source, k1, k2, false))
        }
        return this
    }

    /** 按 a.b[0].c 取值；不是 JSON 或路径为空时返回整段。 */
    private fun extract(raw: String, path: String): String {
        val p = path.trim()
        if (p.isEmpty()) return raw.trim()
        var el: JsonElement = JsonParser.parseString(raw)
        val tokens = Regex("""([^.[\]]+)|\[(\d+)]""").findAll(p).toList()
        for (t in tokens) {
            val idx = t.groupValues[2]
            if (idx.isNotEmpty()) {
                el = el.asJsonArray.get(idx.toInt())
            } else {
                val k = t.groupValues[1]
                el = el.asJsonObject.get(k) ?: throw IOException("没有字段 $k")
            }
        }
        return if (el.isJsonPrimitive) el.asString.trim() else el.toString().trim()
    }

    /**
     * 各家语言码写法不一样：DeepL 要 ZH-HANS / EN-US 这种，Azure 要 zh-Hans / zh-Hant，
     * 百度火山亚马逊只认 zh、zh-TW。统一在这里换算，用户看到的仍是 App 自己的 16 种语言。
     */
    private fun codeFor(preset: String, code: String): String {
        val c = code.trim()
        if (c.isEmpty()) return c
        val low = c.lowercase(Locale.US)
        return when (preset) {
            "deepl" -> when (low) {
                "zh-cn", "zh", "zh-hans" -> "ZH-HANS"
                "zh-tw", "zh-hant" -> "ZH-HANT"
                "en" -> "EN-US"
                "pt" -> "PT-BR"
                else -> c.uppercase(Locale.US)
            }
            "azure" -> when (low) {
                "zh-cn", "zh", "zh-hans" -> "zh-Hans"
                "zh-tw", "zh-hant" -> "zh-Hant"
                else -> c
            }
            "amazon", "yelp" -> when (low) {
                "zh-cn", "zh", "zh-hans" -> "zh"
                "zh-tw", "zh-hant" -> "zh-TW"
                else -> c
            }
            "yandex" -> when (low) {
                "zh-cn", "zh", "zh-hans", "zh-tw", "zh-hant" -> "zh"
                else -> c
            }
            "volc" -> when (low) {
                "zh-cn", "zh", "zh-hans" -> "zh"
                "zh-tw", "zh-hant" -> "zh-Hant"
                else -> c
            }
            "baidu" -> when (low) {
                "zh-cn", "zh", "zh-hans" -> "zh"
                "zh-tw", "zh-hant" -> "cht"
                "ja" -> "jp"
                "ko" -> "kor"
                "fr" -> "fra"
                "es" -> "spa"
                "ar" -> "ara"
                "vi" -> "vie"
                "tr" -> "tur"
                else -> c
            }
            else -> c
        }
    }

    suspend fun call(e: CustomEngine, text: String, target: String, source: String): String {
        val tgt = codeFor(e.preset, target)
        return when (e.preset) {
            "baidu" -> baidu(e, text, tgt)
            "volc" -> volc(e, text, tgt)
            "amazon" -> amazon(e, text, tgt)
            else -> template(e, text, tgt, source)
        }
    }

    private suspend fun template(e: CustomEngine, text: String, target: String, source: String): String {
        var url = fill(e.url.trim(), text, target, source, e.key1, e.key2, true)
        // DeepL 免费版和付费版是两个域名，密钥（以 :fx 结尾的是免费版）决定走哪个
        if (e.preset == "deepl") {
            val paid = e.key2.trim() == "1" || !e.key1.trim().endsWith(":fx")
            if (paid && url.contains("api-free.deepl.com")) url = url.replace("api-free.deepl.com", "api.deepl.com")
        }
        if (url.isBlank() || !url.startsWith("http")) throw IOException("地址无效")
        val b = Request.Builder().url(url).header("User-Agent", UA)
        b.headers(e.headers, text, target, source, e.key1, e.key2)
        val method = e.method.trim().uppercase(Locale.US)
        if (method == "POST" || method == "PUT") {
            val payload = fill(e.body, text, target, source, e.key1, e.key2, false)
            val ct = e.headers.split('\n').map { it.trim() }
                .firstOrNull { it.startsWith("Content-Type:", true) }
                ?.substringAfter(':')?.trim()?.takeIf { it.isNotBlank() }
                ?: "application/json"
            b.post(payload.toRequestBody(ct.toMediaType()))
        }
        return http.newCall(b.build()).await().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val out = extract(raw, e.path)
            if (out.isBlank()) throw IOException("返回为空")
            out
        }
    }

    // ---------------- 需要签名的厂商 ----------------

    private fun md5(s: String): String {
        val d = MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }
    }

    private fun hmac(key: ByteArray, data: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data.toByteArray(Charsets.UTF_8))
    }

    private fun sha256Hex(s: String): String {
        val d = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }
    }

    private fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }

    /** 百度：sign = MD5(appid + 原文 + salt + 密钥)。 */
    private suspend fun baidu(e: CustomEngine, text: String, target: String): String {
        val salt = System.currentTimeMillis().toString()
        val lang = mapOf(
            "zh-CN" to "zh", "zh-TW" to "cht", "en" to "en", "ja" to "jp", "ko" to "kor",
            "de" to "de", "fr" to "fra", "es" to "spa", "pt" to "pt", "ru" to "ru",
            "ar" to "ara", "th" to "th", "vi" to "vie", "id" to "id", "tr" to "tur", "hi" to "hi"
        )[target] ?: target
        val sign = md5(e.key1 + text + salt + e.key2)
        val u = "https://fanyi-api.baidu.com/api/trans/vip/translate" +
            "?q=" + urlEnc(text) + "&from=auto&to=" + lang +
            "&appid=" + urlEnc(e.key1) + "&salt=" + salt + "&sign=" + sign
        val req = Request.Builder().url(u).header("User-Agent", UA).get().build()
        return http.newCall(req).await().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val o = JsonParser.parseString(raw).asJsonObject
            o.get("error_code")?.asString?.let { throw IOException("错误码 $it") }
            val arr = o.getAsJsonArray("trans_result") ?: throw IOException("返回为空")
            arr.firstOrNull()?.asJsonObject?.get("dst")?.asString?.trim()
                ?.takeIf { it.isNotBlank() } ?: throw IOException("返回为空")
        }
    }

    /** 火山引擎 v4 签名（与 AWS SigV4 同结构）：服务 translate，区域默认 cn-north-1。 */
    private suspend fun volc(e: CustomEngine, text: String, target: String): String {
        val region = e.key2.takeIf { it.contains("-") } ?: "cn-north-1"
        val host = "translate.volcengineapi.com"
        val payload = "{\"TargetLanguage\":\"$target\",\"TextList\":[\"${jsonEsc(text)}\"]}"
        val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val xDate = fmt.format(Date())
        val shortDate = xDate.substring(0, 8)
        val contentType = "application/json"
        val bodyHash = sha256Hex(payload)
        val canonicalHeaders = "content-type:$contentType\nhost:$host\nx-content-sha256:$bodyHash\nx-date:$xDate\n"
        val signedHeaders = "content-type;host;x-content-sha256;x-date"
        val canonicalQuery = "Action=TranslateText&Version=2020-06-01"
        val canonical = "POST\n/\n$canonicalQuery\n$canonicalHeaders\n$signedHeaders\n$bodyHash"
        val scope = "$shortDate/$region/translate/request"
        val toSign = "HMAC-SHA256\n$xDate\n$scope\n${sha256Hex(canonical)}"
        var k = hmac(e.key2.toByteArray(Charsets.UTF_8), shortDate)
        k = hmac(k, region)
        k = hmac(k, "translate")
        k = hmac(k, "request")
        val sig = hex(hmac(k, toSign))
        val auth = "HMAC-SHA256 Credential=${e.key1}/$scope, SignedHeaders=$signedHeaders, Signature=$sig"
        val req = Request.Builder()
            .url("https://$host/?$canonicalQuery")
            .header("X-Date", xDate)
            .header("X-Content-Sha256", bodyHash)
            .header("Content-Type", contentType)
            .header("Authorization", auth)
            .post(payload.toRequestBody(contentType.toMediaType()))
            .build()
        return http.newCall(req).await().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val o = JsonParser.parseString(raw).asJsonObject
            val arr = o.getAsJsonArray("TranslationList") ?: throw IOException("返回为空")
            arr.firstOrNull()?.asJsonObject?.get("Translation")?.asString?.trim()
                ?.takeIf { it.isNotBlank() } ?: throw IOException("返回为空")
        }
    }

    /** Amazon Translate SigV4。 */
    private suspend fun amazon(e: CustomEngine, text: String, target: String): String {
        // 区域从接口地址里取（可在地址栏改成自己的区域），SecretKey 才是 key2，两者不能混用
        val region = Regex("translate\\.([a-z0-9-]+)\\.amazonaws\\.com").find(e.url)?.groupValues?.get(1) ?: "us-east-1"
        val secret = e.key2
        val host = "translate.$region.amazonaws.com"
        val payload = "{\"Text\":\"${jsonEsc(text)}\",\"SourceLanguageCode\":\"auto\",\"TargetLanguageCode\":\"$target\"}"
        val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val amzDate = fmt.format(Date())
        val shortDate = amzDate.substring(0, 8)
        val contentType = "application/x-amz-json-1.1"
        val bodyHash = sha256Hex(payload)
        val canonicalHeaders = "content-type:$contentType\nhost:$host\nx-amz-date:$amzDate\n"
        val signedHeaders = "content-type;host;x-amz-date"
        val canonical = "POST\n/\n\n$canonicalHeaders\n$signedHeaders\n$bodyHash"
        val scope = "$shortDate/$region/translate/aws4_request"
        val toSign = "AWS4-HMAC-SHA256\n$amzDate\n$scope\n${sha256Hex(canonical)}"
        var k = hmac(("AWS4" + secret).toByteArray(Charsets.UTF_8), shortDate)
        k = hmac(k, region)
        k = hmac(k, "translate")
        k = hmac(k, "aws4_request")
        val sig = hex(hmac(k, toSign))
        val auth = "AWS4-HMAC-SHA256 Credential=${e.key1}/$scope, SignedHeaders=$signedHeaders, Signature=$sig"
        val req = Request.Builder()
            .url("https://$host/")
            .header("X-Amz-Date", amzDate)
            .header("X-Amz-Target", "AWSShineFrontendService_20170701.TranslateText")
            .header("Content-Type", contentType)
            .header("Authorization", auth)
            .post(payload.toRequestBody(contentType.toMediaType()))
            .build()
        return http.newCall(req).await().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val o = JsonParser.parseString(raw).asJsonObject
            o.get("TranslatedText")?.asString?.trim()?.takeIf { it.isNotBlank() }
                ?: throw IOException("返回为空")
        }
    }

    data class Outcome(val ok: Boolean, val ms: Long, val sample: String, val error: String?)

    suspend fun test(e: CustomEngine, target: String): Outcome {
        val t0 = System.nanoTime()
        return try {
            val out = call(e, "Hello, world! This is a translation test.", target, "en")
            Outcome(true, (System.nanoTime() - t0) / 1_000_000, out.take(120), null)
        } catch (ex: Exception) {
            Outcome(false, (System.nanoTime() - t0) / 1_000_000, "", ex.message ?: "")
        }
    }

    /** 依次试启用的引擎（最快的先试），第一个真正翻出内容的就是它；全失败返回 null。 */
    suspend fun tryAll(text: String, target: String, source: String?): Pair<String, String>? {
        for (e in enabled()) {
            try {
                val out = call(e, text, target, source ?: "auto")
                if (out.isNotBlank() && !(out.trim() == text.trim() && text.trim().length >= 12)) {
                    return out to (e.name.ifBlank { e.id })
                }
            } catch (ex: kotlinx.coroutines.CancellationException) {
                throw ex
            } catch (ex: Exception) {
                // 这个接口现在不通，换下一个
            }
        }
        return null
    }

    private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!cont.isCancelled) cont.resumeWithException(e)
            }
            override fun onResponse(call: Call, response: Response) {
                if (cont.isActive) cont.resume(response) else response.close()
            }
        })
    }
}
