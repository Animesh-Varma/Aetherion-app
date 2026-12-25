package dev.animeshvarma.aetherion.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileConfigSupportTest {

    @Test
    fun signedBodyIsExactCompactJsonWithObservedKeys() {
        val body = MobileConfigConstants.signedBody("dummy-device-id", "dummy-family-id")
        assertEquals(
            "SIGNATURE.{\"query_hash\":\"b852ff09c77f3f39784ab5a3fd92fba7\"," +
                "\"one_query_hash\":\"6ffcc9dc6ac1b8133d88d9f3d636304800d474805da3ce1fb54c1c5baeaf4f21\"," +
                "\"bool_opt_policy\":\"0\",\"device_id\":\"dummy-device-id\"," +
                "\"family_device_id\":\"dummy-family-id\",\"fetch_type\":\"SYNC_FULL\"," +
                "\"unit_type\":\"1\",\"use_case\":\"STANDARD\"," +
                "\"fetch_mode\":\"CONFIG_SYNC_ONLY\",\"missing_params_count\":\"0\"," +
                "\"mobileconfigsessionless\":\"\"}",
            body
        )
        assertFalse(body.contains("\"api_version\""))
        assertFalse(body.contains("\"schema_hash\""))
        assertFalse(body.contains("\"ids\""))
        assertFalse(body.contains("\"client_config_ids\""))
        assertEquals(
            listOf(
                "36878096738025908",
                "36878096738091445",
                "36878096738156982"
            ),
            MobileConfigConstants.TARGET_IDS
        )
    }

    @Test
    fun parsesPlainConfigMapAndSummaryNeverLogsRawValues() {
        val body = """
            {"schema_hash":"synthetic_hash","configs":{
              "36878096738025908":"synthTdVal1",
              "36878096738091445":"x-meta-tasos-congestion-config",
              "36878096738156982":"s9_9"
            }}
        """.trimIndent()
        val inspection = MobileConfigParser.inspect(body.toByteArray(), "application/json")
        assertEquals("json", inspection.bodyKind)
        assertEquals("synthTdVal1", inspection.values.tdV2)
        assertEquals("x-meta-tasos-congestion-config", inspection.values.congestionKey)
        assertEquals("s9_9", inspection.values.congestionValue)
        assertTrue(inspection.congestionKeyCanonical)
        assertTrue(inspection.topLevelKeys.contains("schema_hash:string"))
        assertTrue(inspection.topLevelKeys.contains("configs:object"))
        val td = inspection.targets.first { it.id == MobileConfigConstants.TD_V2_ID }
        assertTrue(td.presentInJson)
        assertEquals(11, td.valueLength)
        assertEquals("safe_token", td.valueFormat)

        val summary = inspection.sanitizedSummary(200, headersReady = true)
        assertTrue(summary.contains("status=200"))
        assertTrue(summary.contains("body_kind=json"))
        assertTrue(summary.contains("body_bytes="))
        assertTrue(summary.contains("top_keys=[schema_hash:string,configs:object]"))
        assertTrue(summary.contains("td_v2=json/raw type=string len=11 format=safe_token"))
        assertTrue(summary.contains("cong_key=json/raw type=string len=30 format=safe_token"))
        assertTrue(summary.contains("cong_value=json/raw type=string len=4 format=safe_token"))
        assertTrue(summary.contains("congestion_key_canonical=true"))
        assertTrue(summary.contains("headers_ready=true"))
        assertFalse(summary.contains("synthTdVal1"))
        assertFalse(summary.contains("s9_9"))
        assertFalse(summary.contains("synthetic_hash"))
    }

    @Test
    fun parsesIdValueObjectFormWithoutLeakingValues() {
        val body = """
            {"configParamsMap":[
              {"id":"36878096738025908","value":"vTd998877"},
              {"name":"36878096738156982","config_value":"vC9"}
            ]}
        """.trimIndent()
        val inspection = MobileConfigParser.inspect(body.toByteArray(), "application/json")
        assertEquals("vTd998877", inspection.values.tdV2)
        assertEquals("vC9", inspection.values.congestionValue)
        val summary = inspection.sanitizedSummary(200, headersReady = true)
        assertFalse(summary.contains("vTd998877"))
        assertFalse(summary.contains("vC9"))
    }

    @Test
    fun opaqueP64vOrNonJsonReportsStructureWithoutValues() {
        val opaque = """{"schema_hash":"h","plv4":"QkxPQl9PUEFRVUVfREFUQQ==","configParamsMap":[]}"""
        val inspection = MobileConfigParser.inspect(opaque.toByteArray(), "application/json")
        assertEquals("json", inspection.bodyKind)
        assertFalse(inspection.values.hasAny())
        assertEquals(listOf("schema_hash:string", "plv4:string", "configParamsMap:array"), inspection.topLevelKeys)
        val summary = inspection.sanitizedSummary(200, headersReady = false)
        assertTrue(summary.contains("plv4:string"))
        assertFalse(summary.contains("QkxPQl9PUEFRVUVfREFUQQ=="))
        assertTrue(inspection.targets.all { !it.presentInJson })

        val html = "<html>not json</html>".toByteArray()
        val nonJson = MobileConfigParser.inspect(html, "text/html")
        assertEquals("non_json", nonJson.bodyKind)
        assertFalse(nonJson.values.hasAny())

        val binary = byteArrayOf(0, 1, 2, 3, 4, 5)
        val binInspection = MobileConfigParser.inspect(binary, "application/octet-stream")
        assertEquals("binary", binInspection.bodyKind)
        assertEquals(6, binInspection.bodyLength)
        assertFalse(binInspection.values.hasAny())
    }

    @Test
    fun errorMessageAndStatusAreLoggedOnlyWhenStrictlySafe() {
        val safeBody = """{"status":"fail","message":"Invalid signed_body: missing field"}"""
        val safe = MobileConfigParser.inspect(safeBody.toByteArray(), "application/json")
        val safeSummary = safe.sanitizedSummary(400, headersReady = false)
        assertTrue(safeSummary.contains("error_message_safe=Invalid signed_body: missing field"))
        assertTrue(safeSummary.contains("json_status_safe=fail"))

        val unsafeBody = """{"status":"abcdef1234567890abcd","message":"user@example.com token abcdef0123456789"}"""
        val unsafe = MobileConfigParser.inspect(unsafeBody.toByteArray(), "application/json")
        val unsafeSummary = unsafe.sanitizedSummary(400, headersReady = false)
        assertFalse(unsafeSummary.contains("user@example.com"))
        assertFalse(unsafeSummary.contains("abcdef0123456789"))
        assertFalse(unsafeSummary.contains("abcdef1234567890abcd"))
        assertTrue(unsafeSummary.contains("error_message_len="))
        assertTrue(unsafeSummary.contains("json_status_len="))

        val longBody = "{\"status\":\"" + "a".repeat(81) +
            "\",\"message\":\"" + "b".repeat(81) + "\"}"
        val long = MobileConfigParser.inspect(longBody.toByteArray(), "application/json")
        val longSummary = long.sanitizedSummary(400, headersReady = false)
        assertTrue(longSummary.contains("error_message_len=81"))
        assertTrue(longSummary.contains("json_status_len=81"))
        assertFalse(longSummary.contains("b".repeat(81)))
        assertFalse(longSummary.contains("a".repeat(81)))
    }

    @Test
    fun summarizesNestedConfigsStructureWithoutLoggingRawValues() {
        val body = """
            {"configs":{
              "schema_hash":"syntheticSchemaHash",
              "version":"4",
              "params_map":{"k":"vSecretVal"},
              "nested":{"foo":"barSecret","bad key":"badKeySecret"},
              "count":7,
              "enabled":true,
              "list":[1,2]
            },"status":"ok"}
        """.trimIndent()
        val inspection = MobileConfigParser.inspect(body.toByteArray(), "application/json")
        assertEquals(7, inspection.configs.keyCount)
        assertEquals("object", inspection.configs.containerType)
        val summary = inspection.sanitizedSummary(200, headersReady = false)
        assertTrue(summary.contains("configs_kind=object configs_key_count=7"))
        assertTrue(summary.contains("schema_hash:string(len=19,fmt=safe_token)"))
        assertTrue(summary.contains("version:string(len=1,fmt=safe_token)"))
        assertTrue(summary.contains("params_map:object(size=1)"))
        assertTrue(summary.contains("params_map.k:string(len=10,fmt=safe_token)"))
        assertTrue(summary.contains("nested:object(size=2)"))
        assertTrue(summary.contains("nested.foo:string(len=9,fmt=safe_token)"))
        assertTrue(summary.contains("count:number"))
        assertTrue(summary.contains("enabled:boolean"))
        assertTrue(summary.contains("list:array(size=2)"))
        assertTrue(summary.contains("configs_indicator_fields=["))
        assertTrue(summary.contains("schema_hash:string(len=19,fmt=safe_token)"))
        assertTrue(summary.contains("version:string(len=1,fmt=safe_token)"))
        assertTrue(summary.contains("params_map:object(size=1)"))
        assertFalse(summary.contains("syntheticSchemaHash"))
        assertFalse(summary.contains("vSecretVal"))
        assertFalse(summary.contains("barSecret"))
        assertFalse(summary.contains("badKeySecret"))
        assertFalse(summary.contains("bad key"))
    }

    @Test
    fun storeRejectsUnsafeHeaderNamesAndControlCharacters() {
        assertTrue(MobileConfigStore.isSafeHeaderName("x-meta-tasos-congestion-config"))
        assertFalse(MobileConfigStore.isSafeHeaderName("Bad Header"))
        assertFalse(MobileConfigStore.isSafeHeaderName("x-test\r\nInjected"))
        assertTrue(MobileConfigStore.isSafeConfigValue("abc_123-XYZ"))
        assertFalse(MobileConfigStore.isSafeConfigValue(""))
        assertFalse(MobileConfigStore.isSafeConfigValue("bad\nvalue"))
        assertFalse(MobileConfigStore.isSafeConfigValue("x".repeat(513)))
        assertNull(MobileConfigParser.inspect(ByteArray(0), "application/json").values.tdV2)
    }
}
