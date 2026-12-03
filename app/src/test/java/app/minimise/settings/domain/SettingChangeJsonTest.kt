package app.minimise.settings.domain

import app.minimise.apps.domain.AppKind
import java.time.LocalTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** Pending changes are stored as JSON, so the format must round-trip and carry its type. */
class SettingChangeJsonTest {
    private fun roundTrip(change: SettingChange): SettingChange =
        Json.decodeFromString(SettingChange.serializer(), Json.encodeToString(SettingChange.serializer(), change))

    @Test
    fun `changes survive a round trip`() {
        assertEquals(SetAppKind("com.instagram.android", AppKind.TOOL), roundTrip(SetAppKind("com.instagram.android", AppKind.TOOL)))
        assertEquals(SetBudget(60), roundTrip(SetBudget(60)))
    }

    @Test
    fun `a mode switch keeps its end, and one stored before ends existed reads without one`() {
        assertEquals(SetManualMode(3, untilEpochMillis = 1_000L), roundTrip(SetManualMode(3, untilEpochMillis = 1_000L)))
        val old = Json.decodeFromString(SettingChange.serializer(), """{"type":"set_manual_mode","modeId":3}""")
        assertEquals(SetManualMode(3, untilEpochMillis = null), old)
    }

    @Test
    fun `new modes are told apart by name, edits by id`() {
        val add = SaveMode(0, 20, null, 0, 0, 0, name = "Commute")
        assertEquals(add, roundTrip(add))
        assertEquals("mode:new:Commute", add.key)
        assertEquals("mode:5", SaveMode(5, 20, null, 0, 0, 0).key)
        assertEquals("mode:5", RemoveMode(5).key)
        assertEquals(SetBreatheWait("pkg.whatsapp", 30), roundTrip(SetBreatheWait("pkg.whatsapp", 30)))
    }

    @Test
    fun `a day start keeps its minute and its type name`() {
        assertEquals(SetDayStart(90), roundTrip(SetDayStart(90)))
        assertEquals(LocalTime.of(1, 30), SetDayStart(90).time)
        assertEquals(SetDayStart(360), SetDayStart.of(LocalTime.of(6, 0)))
        val json = Json.encodeToString(SettingChange.serializer(), SetDayStart(240))
        assertEquals("""{"type":"set_day_start","minute":240}""", json)
    }

    @Test
    fun `vault pause steps keep their seconds and their type name`() {
        assertEquals(SetWaitSteps(listOf(10, 30, 60, 120, 300)), roundTrip(SetWaitSteps(listOf(10, 30, 60, 120, 300))))
        val json = Json.encodeToString(SettingChange.serializer(), SetWaitSteps(listOf(5, 10)))
        assertEquals("""{"type":"set_wait_steps","seconds":[5,10]}""", json)
    }

    @Test
    fun `an app's own vault pause keeps its type name`() {
        assertEquals(SetVaultWait("pkg.instagram", 120), roundTrip(SetVaultWait("pkg.instagram", 120)))
        assertEquals(SetVaultWait("pkg.instagram", null), roundTrip(SetVaultWait("pkg.instagram", null)))
        val json = Json.encodeToString(SettingChange.serializer(), SetVaultWait("a", 60))
        assertEquals("set_vault_wait", Json.parseToJsonElement(json).jsonObject["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `json carries a stable type name`() {
        val json = Json.encodeToString(SettingChange.serializer(), SetBudget(30))
        assertEquals("set_budget", Json.parseToJsonElement(json).jsonObject["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `places keep their type names, and new ones are told apart by name`() {
        val add = SavePlace(0, "Home", modeId = 3, radiusMeters = 200, latitude = 51.5, longitude = -0.12)
        assertEquals(add, roundTrip(add))
        assertEquals("place:new:Home", add.key)
        assertEquals("place:4", SavePlace(4, "Home", 3, 200).key)
        assertEquals("place:4", RemovePlace(4).key)
        assertEquals(SetAwayMode(null), roundTrip(SetAwayMode(null)))
        assertEquals("save_place", Json.parseToJsonElement(Json.encodeToString(SettingChange.serializer(), add)).jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("remove_place", Json.parseToJsonElement(Json.encodeToString(SettingChange.serializer(), RemovePlace(4))).jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("set_away_mode", Json.parseToJsonElement(Json.encodeToString(SettingChange.serializer(), SetAwayMode(2))).jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals(SavePlace(0, "Home", 3, 200), add.withoutCoordinates())
    }
}
