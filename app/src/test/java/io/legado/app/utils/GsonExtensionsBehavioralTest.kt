package io.legado.app.utils

import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.LocalDate

class GsonExtensionsBehavioralTest {

    private data class Sample(val name: String? = null, val count: Int? = null, val date: LocalDate? = null)

    @Test
    fun `MapDeserializerDoubleAsIntFix converts whole numbers to Long and preserves fractions`() {
        val json = """{"whole":3.0,"frac":3.5,"flag":true,"text":"hi","empty":null,"arr":[1,2.5,false,{"nested":4}]}"""
        val type = object : TypeToken<Map<String?, Any?>?>() {}.type
        val parsed = GSON.fromJson<Map<String?, Any?>>(json, type)
        assertEquals(3L, parsed["whole"])
        assertEquals(3.5, parsed["frac"])
        assertEquals(true, parsed["flag"])
        assertEquals("hi", parsed["text"])
        assertNull(parsed["empty"])
        @Suppress("UNCHECKED_CAST")
        val arr = parsed["arr"] as List<Any?>
        assertEquals(1L, arr[0])
        assertEquals(2.5, arr[1])
        assertEquals(false, arr[2])
        @Suppress("UNCHECKED_CAST")
        assertEquals(4L, (arr[3] as Map<String?, Any?>)["nested"])
    }

    @Test
    fun `LocalDateTypeAdapter handles ISO strings legacy objects invalid dates and nulls`() {
        assertEquals(LocalDate.of(2026, 12, 26), GSON.fromJson("\"2026-12-26\"", LocalDate::class.java))
        val legacy = """{"year":2025,"month":"03","day":9,"ignored":"x"}"""
        assertEquals(LocalDate.of(2025, 3, 9), GSON.fromJson(legacy, LocalDate::class.java))
        assertNull(GSON.fromJson("""{"year":2025,"month":2,"day":30}""", LocalDate::class.java))
        assertNull(GSON.fromJson("null", LocalDate::class.java))
        assertNull(GSON.fromJson("123", LocalDate::class.java))
        assertEquals("\"2026-01-02\"", GSON.toJson(LocalDate.of(2026, 1, 2), LocalDate::class.java))
    }

    @Test
    fun `IntJsonDeserializer and StringJsonDeserializer coerce primitives and skip invalid types`() {
        val intDeserializer = IntJsonDeserializer()
        val intType = Int::class.java
        assertEquals(42, intDeserializer.deserialize(JsonParser.parseString("42"), intType, null))
        assertNull(intDeserializer.deserialize(JsonParser.parseString("\"42\""), intType, null))
        assertNull(intDeserializer.deserialize(JsonParser.parseString("{}"), intType, null))

        val stringDeserializer = StringJsonDeserializer()
        val stringType = String::class.java
        assertEquals("abc", stringDeserializer.deserialize(JsonParser.parseString("\"abc\""), stringType, null))
        assertEquals("7", stringDeserializer.deserialize(JsonParser.parseString("7"), stringType, null))
        assertNull(stringDeserializer.deserialize(JsonParser.parseString("null"), stringType, null))
        assertEquals("{\"a\":1}", stringDeserializer.deserialize(JsonParser.parseString("{\"a\":1}"), stringType, null))
    }

    @Test
    fun `fromJsonObject and fromJsonArray handle String and InputStream inputs and reject nulls`() {
        assertTrue(GSON.fromJsonObject<Sample>(null as String?).isFailure)
        assertTrue(GSON.fromJsonObject<Sample>(null as InputStream?).isFailure)
        assertTrue(GSON.fromJsonArray<Sample>(null as String?).isFailure)
        assertTrue(GSON.fromJsonArray<Sample>(null as InputStream?).isFailure)

        assertTrue(GSON.fromJsonArray<Sample>("""[{"name":"a"},null]""").isFailure)
        assertTrue(
            GSON.fromJsonArray<Sample>(
                ByteArrayInputStream("""[{"name":"a"},null]""".toByteArray(Charsets.UTF_8))
            ).isFailure
        )

        val obj = GSON.fromJsonObject<Sample>(
            ByteArrayInputStream("""{"name":"book","count":5,"date":"2026-05-01"}""".toByteArray(Charsets.UTF_8))
        ).getOrThrow()
        assertEquals("book", obj.name)
        assertEquals(5, obj.count)
        assertEquals(LocalDate.of(2026, 5, 1), obj.date)

        val list = GSON.fromJsonArray<Sample>("""[{"name":"one"},{"name":"two"}]""").getOrThrow()
        assertEquals(listOf("one", "two"), list.map { it.name })
    }

    @Test
    fun `writeToOutputStream serializes single objects and lists while skipping null items`() {
        val singleOut = ByteArrayOutputStream()
        GSON.writeToOutputStream(singleOut, Sample(name = "solo", count = 1))
        val single = GSON.fromJsonObject<Sample>(singleOut.toString("UTF-8")).getOrThrow()
        assertEquals("solo", single.name)
        assertNotNull(single.count)

        val listOut = ByteArrayOutputStream()
        GSON.writeToOutputStream(listOut, listOf(Sample(name = "first"), null, Sample(name = "second")))
        val list = GSON.fromJsonArray<Sample>(listOut.toString("UTF-8")).getOrThrow()
        assertEquals(listOf("first", "second"), list.map { it.name })
    }
}
