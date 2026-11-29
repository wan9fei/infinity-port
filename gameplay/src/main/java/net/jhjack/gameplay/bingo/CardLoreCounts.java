package net.jhjack.gameplay.bingo;

import java.util.Map;

/** Resolve only numeric card placeholders before Bingo parses a lore component's JSON. */
public final class CardLoreCounts {
    private CardLoreCounts() {}

    public static String resolve(String id, String json, Map<String, String> substitutions) {
        if (!id.startsWith("infinity_bingo:") || json.indexOf('%') < 0) return json;
        return replace(replace(json, "%min%", substitutions), "%max%", substitutions);
    }

    private static String replace(String json, String token, Map<String, String> substitutions) {
        String value = substitutions.get(token);
        // Do not inject arbitrary text into the serialized JSON.
        if (value == null || value.isEmpty() || !value.chars().allMatch(c -> c >= '0' && c <= '9')) return json;
        return json.replace(token, value);
    }
}
