package net.jhjack.gameplay.defaults;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** {@link JsonMerge} 的纯逻辑测试：深度合并、保留未知键、数组整体替换、幂等。 */
class JsonMergeTest {

    private static JsonObject parse(String text) {
        return JsonParser.parseString(text).getAsJsonObject();
    }

    @Test
    void mergesNestedObjectsAndCountsChangedAndAdded() {
        JsonObject existing = parse("""
                {"a":1,"nested":{"x":1,"keep":"user"}}
                """);
        JsonObject preset = parse("""
                {"a":2,"nested":{"x":2,"y":true},"newKey":"v"}
                """);
        JsonMerge.Result result = JsonMerge.merge(existing, preset);
        assertTrue(result.hasChanges());
        assertEquals(2, result.changed()); // a, nested.x
        assertEquals(2, result.added()); // nested.y, newKey
        assertEquals(0, result.unchanged()); // unchanged 只统计「预设键里已相等」的数量
        assertEquals(2, result.merged().get("a").getAsInt());
        assertTrue(result.merged().getAsJsonObject("nested").get("y").getAsBoolean());
        assertEquals("user", result.merged().getAsJsonObject("nested").get("keep").getAsString());
        assertEquals("v", result.merged().get("newKey").getAsString());
        assertTrue(result.changedPaths().contains("nested.x"));
        assertTrue(result.addedPaths().contains("nested.y"));
    }

    @Test
    void existingOnlyKeysArePreservedAndNotCounted() {
        JsonObject existing = parse("{\"a\":1,\"userOnly\":{\"k\":\"v\"}}");
        JsonObject preset = parse("{\"a\":1}");
        JsonMerge.Result result = JsonMerge.merge(existing, preset);
        assertFalse(result.hasChanges());
        assertEquals(1, result.unchanged());
        assertEquals("v", result.merged().getAsJsonObject("userOnly").get("k").getAsString());
    }

    @Test
    void nullPresetValueIsTreatedAsAbsentDefaultKey() {
        // Bingo 的 canonical 写盘会省略 timeLimit:null；若把「预设 null + 现有缺键」算 added，
        // 每次 /gameplay defaults 都会把 null 写回、下一次又缺失，破坏幂等。
        JsonObject existing = parse("{\"isKeepInventory\":true}");
        JsonObject preset = parse("{\"isKeepInventory\":true,\"timeLimit\":null}");
        JsonMerge.Result result = JsonMerge.merge(existing, preset);
        assertFalse(result.hasChanges());
        assertEquals(2, result.unchanged()); // isKeepInventory + timeLimit(null==absent)
        assertFalse(result.merged().has("timeLimit"));
        // 但显式 null -> 非 null 或非 null -> null 仍然算变化。
        JsonMerge.Result changed = JsonMerge.merge(parse("{\"timeLimit\":60}"), preset);
        assertEquals(1, changed.changed());
        assertTrue(changed.merged().has("timeLimit"));
    }

    @Test
    void nullPresetValueIsWrittenWhenExistingKeyAlreadyNull() {
        JsonObject existing = parse("{\"timeLimit\":null,\"a\":1}");
        JsonObject preset = parse("{\"timeLimit\":null,\"a\":1}");
        JsonMerge.Result result = JsonMerge.merge(existing, preset);
        assertFalse(result.hasChanges());
        assertEquals(2, result.unchanged());
    }

    @Test
    void secondMergeIsIdempotent() {
        JsonObject existing = parse("{\"a\":1}");
        JsonObject preset = parse("{\"a\":2,\"b\":3}");
        JsonMerge.Result first = JsonMerge.merge(existing, preset);
        String written = JsonMerge.render(first.merged());
        JsonMerge.Result second = JsonMerge.merge(JsonMerge.parse(written), preset);
        assertFalse(second.hasChanges(), "第二次合并必须 changed=0/added=0");
        assertEquals(0, second.changed());
        assertEquals(0, second.added());
    }

    @Test
    void arraysAreComparedAsWholeAndReplaced() {
        JsonObject existing = parse("{\"arr\":[1,2,3]}");
        JsonObject preset = parse("{\"arr\":[1,4,3]}");
        JsonMerge.Result result = JsonMerge.merge(existing, preset);
        assertEquals(1, result.changed());
        assertEquals("[1,4,3]", result.merged().get("arr").toString());

        JsonMerge.Result same = JsonMerge.merge(parse("{\"arr\":[1,4,3]}"), preset);
        assertFalse(same.hasChanges());
    }

    @Test
    void nullExistingMeansAllKeysAreAdded() {
        JsonMerge.Result result = JsonMerge.merge(null, parse("{\"a\":1,\"nested\":{\"x\":1}}"));
        assertEquals(0, result.changed());
        assertEquals(2, result.added());
        assertEquals(1, result.merged().get("a").getAsInt());
    }

    @Test
    void commentFieldsAreNotMergedIntoConfig() {
        JsonMerge.Result result = JsonMerge.merge(parse("{\"a\":1}"),
                parse("{\"$comment\":\"docs\",\"a\":1}"));
        assertFalse(result.merged().has("$comment"));
        assertFalse(result.hasChanges());
    }

    @Test
    void renderProducesParseablePrettyJsonWithTrailingNewline() {
        JsonObject object = parse("{\"z\":[1,2],\"nested\":{\"a\":true},\"str\":\"x\"}");
        String text = JsonMerge.render(object);
        assertNotNull(text);
        assertTrue(text.endsWith("\n"));
        assertTrue(text.contains("\n  "));
        JsonMerge.Result roundTrip = JsonMerge.merge(JsonMerge.parse(text), object);
        assertFalse(roundTrip.hasChanges());
    }

    @Test
    void invalidJsonIsRejectedOrReportedAsNull() {
        assertThrows(IllegalArgumentException.class, () -> JsonMerge.parse("{not json"));
        assertThrows(IllegalArgumentException.class, () -> JsonMerge.parse("[]"));
        assertThrows(IllegalArgumentException.class, () -> JsonMerge.parse(""));
        assertEquals(null, JsonMerge.tryParse(""));
        assertEquals(null, JsonMerge.tryParse("{not json"));
        assertNotNull(JsonMerge.tryParse("{\"a\":1}"));
    }
}
