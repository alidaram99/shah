package io.miro.shah.core.coach

import io.miro.shah.core.coach.config.CoachLanguage
import io.miro.shah.core.coach.config.CoachModels
import io.miro.shah.core.coach.config.CoachSettings
import io.miro.shah.core.coach.config.Provider
import io.miro.shah.core.coach.llm.ConnectionResult
import io.miro.shah.core.coach.llm.ConnectionTester
import io.miro.shah.core.coach.llm.LlmClientFactory
import io.miro.shah.core.coach.llm.LlmError
import io.miro.shah.core.coach.llm.LlmErrorText
import io.miro.shah.core.coach.security.AesGcmSecretStore
import io.miro.shah.core.coach.security.InMemorySecretStore
import io.miro.shah.core.coach.security.KeyValueStore
import java.util.Base64
import javax.crypto.KeyGenerator
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConnectionAndSecretsTest {
    private val server = MockWebServer()
    @Before fun setUp() = server.start()
    @After fun tearDown() = server.shutdown()

    private fun factory(provider: Provider) = LlmClientFactory(InMemorySecretStore().apply { put(provider, FAKE_KEY) })
    private fun settings(p: Provider, model: String? = null) = CoachSettings(provider = p, modelId = model, baseUrl = server.url("/").toString())

    private fun test(p: Provider, response: MockResponse, model: String? = null): ConnectionResult = runBlocking {
        server.enqueue(response)
        val s = settings(p, model)
        var t = 1_000L
        ConnectionTester(clock = { t.also { t += 1_200 } }).test(factory(p).create(s)!!, s)
    }

    @Test fun anthropic_okIsTinyRequest() {
        val r = test(Provider.ANTHROPIC, Anth.message(Anth.text(0, "po"), Anth.stop("max_tokens", 16)))
        assertTrue(r is ConnectionResult.Ok)
        assertEquals(1_200L, (r as ConnectionResult.Ok).millis)
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("16", body["max_tokens"].toString())
        assertFalse("tools" in body)
        assertEquals("متصل · ردّ خلال 1.2 ث", LlmErrorText.connected(r.millis, CoachLanguage.AR))
        assertEquals("Connected · replied in 1.2 s", LlmErrorText.connected(r.millis, CoachLanguage.EN))
    }

    @Test fun anthropic_errorClasses() {
        fun err(code: Int, type: String, msg: String) = jsonResponse(code, """{"type":"error","error":{"type":"$type","message":"$msg"}}""")
        assertTrue(fail(test(Provider.ANTHROPIC, err(401, "authentication_error", "invalid x-api-key"))) is LlmError.InvalidKey)
        assertTrue(fail(test(Provider.ANTHROPIC, err(404, "not_found_error", "model"), model = "claude-nope")) is LlmError.ModelNotFound)
        assertTrue(fail(test(Provider.ANTHROPIC, err(429, "rate_limit_error", "rate"))) is LlmError.RateLimited)
        assertTrue(fail(test(Provider.ANTHROPIC, err(400, "invalid_request_error", "Your credit balance is too low"))) is LlmError.Quota)
    }

    @Test fun openai_okAndErrors() {
        assertTrue(test(Provider.OPENAI, OAI.stream(listOf(OAI.messageItem("m", "pong")))) is ConnectionResult.Ok)
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("16", body["max_output_tokens"].toString())
        fun err(code: Int, type: String, c: String) = jsonResponse(code, """{"error":{"message":"m","type":"$type","param":null,"code":"$c"}}""")
        assertTrue(fail(test(Provider.OPENAI, err(401, "invalid_request_error", "invalid_api_key"))) is LlmError.InvalidKey)
        assertTrue(fail(test(Provider.OPENAI, err(404, "invalid_request_error", "model_not_found"))) is LlmError.ModelNotFound)
        assertTrue(fail(test(Provider.OPENAI, err(429, "insufficient_quota", "credit_balance_exhausted"))) is LlmError.Quota)
    }

    @Test fun noNetworkAtAll() = runBlocking {
        val s = CoachSettings(provider = Provider.ANTHROPIC, baseUrl = "http://127.0.0.1:1/") // nothing listens on port 1: connection refused
        val r = ConnectionTester().test(factory(Provider.ANTHROPIC).create(s)!!, s, timeoutMs = 10_000)
        assertTrue(fail(r) is LlmError.NoNetwork)
    }

    @Test fun testMessages_arabicAndEnglish() {
        assertEquals("المفتاح غير صحيح أو منتهي.", LlmErrorText.test(LlmError.InvalidKey(401, null), CoachLanguage.AR))
        assertEquals("The key is wrong or expired.", LlmErrorText.test(LlmError.InvalidKey(401, null), CoachLanguage.EN))
        assertEquals("هذا النموذج غير متاح لحسابك. اختر نموذجاً آخر.", LlmErrorText.test(LlmError.ModelNotFound(404, null), CoachLanguage.AR))
        assertEquals("Limit reached or provider busy. Try later.", LlmErrorText.test(LlmError.Quota(429, null), CoachLanguage.EN))
        assertEquals("لا يوجد اتصال بالإنترنت.", LlmErrorText.test(LlmError.NoNetwork(null), CoachLanguage.AR))
        assertEquals("No internet. The basic coach can still help.", LlmErrorText.chat(LlmError.NoNetwork(null), CoachLanguage.EN))
        assertEquals("رُفض مفتاح AI. تحقّق منه في الإعدادات.", LlmErrorText.chat(LlmError.InvalidKey(403, null), CoachLanguage.AR))
    }

    private fun fail(r: ConnectionResult): LlmError = (r as ConnectionResult.Failed).error

    // ------------------------------------------------------------------ settings and model ids

    @Test fun defaults_andCapabilities() {
        assertEquals("claude-sonnet-5-5", CoachSettings(provider = Provider.ANTHROPIC).model)
        assertEquals("gpt-6.2-sol", CoachSettings(provider = Provider.OPENAI).model)
        assertEquals(listOf("claude-sonnet-5-5", "claude-opus-5-5", "claude-haiku-5-5"), CoachModels.anthropic.map { it.id })
        assertEquals(listOf("gpt-6.2-sol", "gpt-6.2-astra", "gpt-6-luna"), CoachModels.openai.map { it.id })
        assertNull("Anthropic never gets a temperature", CoachSettings(provider = Provider.ANTHROPIC, temperature = 0.5).effectiveTemperature)
        assertEquals(0.5, CoachSettings(provider = Provider.OPENAI, modelId = "gpt-4.1", temperature = 0.5).effectiveTemperature!!, 0.0)
        assertNull(CoachSettings(provider = Provider.OPENAI, modelId = "gpt-4.1").effectiveEffort)
        assertTrue(CoachModels.describe(Provider.ANTHROPIC, "claude-future-9").acceptsEffort)
    }

    // ------------------------------------------------------------------ key storage (JVM fake of the Keystore key)

    private class MapStore : KeyValueStore {
        val map = HashMap<String, String>()
        override fun getString(name: String) = map[name]
        override fun putString(name: String, value: String) { map[name] = value }
        override fun remove(name: String) { map.remove(name) }
    }

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test fun aesGcm_roundTripPerProvider_ciphertextHidesKey() {
        val raw = MapStore()
        val store = AesGcmSecretStore({ key }, raw)
        store.put(Provider.ANTHROPIC, "  $FAKE_KEY-anthropic  ")
        store.put(Provider.OPENAI, "$FAKE_KEY-openai")
        assertEquals("$FAKE_KEY-anthropic", store.get(Provider.ANTHROPIC))
        assertEquals("$FAKE_KEY-openai", store.get(Provider.OPENAI))
        assertEquals("opic", store.last4(Provider.ANTHROPIC))
        assertTrue(raw.map.values.none { it.contains("test-key") })
        val decoded = raw.map.values.map { String(Base64.getDecoder().decode(it), Charsets.ISO_8859_1) }
        assertTrue(decoded.none { it.contains("test-key") })
        // Fresh IV per write: the same secret encrypts differently.
        val before = raw.map["ai_key_openai"]
        store.put(Provider.OPENAI, "$FAKE_KEY-openai")
        assertNotEquals(before, raw.map["ai_key_openai"])
        store.remove(Provider.OPENAI)
        assertNull(store.get(Provider.OPENAI))
        assertEquals("$FAKE_KEY-anthropic", store.get(Provider.ANTHROPIC))
    }

    @Test fun aesGcm_tamperedOrSwappedCiphertextIsRejected() {
        val raw = MapStore()
        val store = AesGcmSecretStore({ key }, raw)
        store.put(Provider.ANTHROPIC, FAKE_KEY)
        // Copying Anthropic's ciphertext into OpenAI's slot fails (provider is authenticated data).
        raw.map["ai_key_openai"] = raw.map["ai_key_anthropic"]!!
        assertNull(store.get(Provider.OPENAI))
        assertFalse("bad entry removed", "ai_key_openai" in raw.map)
        val bytes = Base64.getDecoder().decode(raw.map["ai_key_anthropic"]!!)
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 1).toByte()
        raw.map["ai_key_anthropic"] = Base64.getEncoder().encodeToString(bytes)
        assertNull(store.get(Provider.ANTHROPIC))
        // A different device key cannot read it either.
        val other = AesGcmSecretStore({ KeyGenerator.getInstance("AES").apply { init(256) }.generateKey() }, raw)
        store.put(Provider.ANTHROPIC, FAKE_KEY)
        assertNull(other.get(Provider.ANTHROPIC))
    }

    @Test fun factory_usesStoreAndKnowsWhenNoKey() {
        val secrets = InMemorySecretStore()
        val f = LlmClientFactory(secrets)
        assertFalse(f.hasKey(Provider.ANTHROPIC))
        assertNull(f.create(CoachSettings(provider = Provider.NONE)))
        secrets.put(Provider.ANTHROPIC, FAKE_KEY)
        assertTrue(f.hasKey(Provider.ANTHROPIC))
        assertFalse(f.hasKey(Provider.OPENAI))
    }
}
