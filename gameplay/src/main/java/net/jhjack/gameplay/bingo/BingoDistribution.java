package net.jhjack.gameplay.bingo;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.SplittableRandom;
import net.jhjack.gameplay.GameplayConfig;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;

/** Derive counts from 25 independent draws. YAMB then uniformly shuffles the selected tiles. */
public final class BingoDistribution {
    public static final int STRUCTURE_LIMIT = 22;
    private static final int KILL = 3, STRUCTURE = 4, OTHER = 5, ITEM = 6;
    private BingoDistribution() {}

    public static boolean valid(int[] values, int total) {
        if (values == null || values.length != GameplayConfig.TIER_COUNT) return false;
        int sum = 0;
        for (int value : values) {
            if (value < 0 || value > total) return false;
            sum += value;
        }
        return sum == total;
    }

    public static int[] sample(long seed, int[] weights) {
        if (!valid(weights, 100)) throw new IllegalArgumentException("档位概率之和必须为 100");
        // Separate stream from YAMB's shuffle and from per-item and composite member rolls.
        SplittableRandom rng = new SplittableRandom(seed ^ 0x92a4c90d81fe76b1L);
        int[] result = new int[GameplayConfig.TIER_COUNT];
        for (int slot = 0; slot < 25; slot++) {
            int roll = rng.nextInt(100);
            for (int i = 0; i < weights.length; i++) {
                roll -= weights[i];
                if (roll < 0) {
                    result[i]++;
                    break;
                }
            }
        }
        return result;
    }

    /** Do not rewrite saved quotas when a draw exceeds the number of distinct tasks. */
    public static int[] limitAdvancements(int[] planned, int capacity) {
        int[] counts = planned.clone();
        if (capacity < 25) {
            // With no world pack only the original vanilla fallback is available.
            counts[OTHER] += counts[KILL] + counts[STRUCTURE];
            counts[KILL] = counts[STRUCTURE] = 0;
            int excess = Math.max(0, counts[OTHER] - Math.max(0, capacity));
            counts[OTHER] -= excess;
            counts[ITEM] += excess;
        } else if (counts[STRUCTURE] > STRUCTURE_LIMIT) {
            counts[ITEM] += counts[STRUCTURE] - STRUCTURE_LIMIT;
            counts[STRUCTURE] = STRUCTURE_LIMIT;
        }
        return counts;
    }

    public static boolean managed(GameplayConfig.Bingo config) {
        return config.applyFilter && GameplayConfig.DEFAULT_BINGO_FILTER.equals(config.filter);
    }

    public static int[] categories(GameplayConfig.Bingo config, long seed, boolean bac) {
        int[] planned = config.probabilityMode ? sample(seed, config.slotWeights) : config.itemDistribution;
        return managed(config) ? limitAdvancements(planned, capacity(bac)) : planned.clone();
    }

    public static int[] counts(GameplayConfig.Bingo config, long seed, boolean bac) {
        return GameplayConfig.yambDistribution(categories(config, seed, bac));
    }

    static int progressCategory(String id) {
        if (id.startsWith("infinity_bingo:kill_")) return KILL;
        if (id.startsWith("infinity_bingo:bac_structure_")) return STRUCTURE;
        return OTHER;
    }

    static int[] progressOn(BingoCardProbe.CardView card) {
        int[] result = new int[3];
        for (var tile : card.tiles()) {
            if ("C".equals(tile.tier())) result[progressCategory(tile.objectiveId()) - KILL]++;
        }
        return result;
    }

    public record Plan(int[] tiers, Set<String> excluded) {}

    /** Shuffle a stable catalogue once and keep only the requested, mutually compatible C goals.
     * Leave objective construction, thresholds, all other tiers and board shuffling to YAMB.
     * The caller's exclusion set can be shared between consecutive cards and must stay untouched. */
    public static Plan plan(GameplayConfig.Bingo config, long seed, boolean bac, Set<String> excluded) {
        int[] slots = categories(config, seed, bac);
        int[] tiers = GameplayConfig.yambDistribution(slots);
        if (!managed(config) || !bac) return new Plan(tiers, excluded);
        List<String> pool = new ArrayList<>(Bac.PROGRESS);
        var rng = new SplittableRandom(seed ^ 0xf2197230bc196b17L);
        var blocked = new HashSet<>(excluded);
        var allowed = new HashSet<String>();
        for (int end = pool.size(); end > 0 && allowed.size() < tiers[3]; end--) {
            int index = rng.nextInt(end);
            String id = pool.get(index);
            pool.set(index, pool.get(end - 1));
            int category = progressCategory(id);
            if (slots[category] == 0 || blocked.contains(id)) continue;
            slots[category]--;
            allowed.add(id);
            excludeConflicts(blocked, id);
        }
        // A reshuffle can explicitly exclude part of a pool. Never resurrect a barred
        // objective or let the native tier picker silently substitute an unrelated C goal.
        tiers[4] += tiers[3] - allowed.size();
        tiers[3] = allowed.size();
        blocked.addAll(Bac.PROGRESS);
        blocked.removeAll(allowed);
        return new Plan(tiers, blocked);
    }

    public static int capacity(boolean bac) {
        return Math.min(25, bac ? Bac.MAIN : Bac.FALLBACK);
    }

    // Read the same catalogue as prepare_bingo_bac.py. A stale world pack can contain
    // some of the current tasks, so checking a single hard-coded item is insufficient.
    private static final class Bac {
        static final Map<String, Identifier> STRUCTURES = new HashMap<>();
        static final List<Identifier> REQUIRED = readRequired();
        static final Map<String, Set<String>> CONFLICTS = readPairs();
        static final List<String> PROGRESS = readPool("infinity_relay_goals", "C");
        static final Set<String> SINGLE_ITEMS = Set.copyOf(readPool("infinity_all_items", "D"));
        static final int MAIN = PROGRESS.size();

        private static Map<String, Set<String>> readPairs() {
            try (var stream = BingoDistribution.class.getResourceAsStream("/infinity/bingo_progress_conflicts.json")) {
                if (stream == null) throw new IOException("Missing progress conflict pairs");
                var data = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
                var map = new HashMap<String, Set<String>>();
                for (var item : data.getAsJsonArray("pairs")) {
                    var pair = item.getAsJsonArray();
                    String a = pair.get(0).getAsString(), b = pair.get(1).getAsString();
                    map.computeIfAbsent(a, ignored -> new HashSet<>()).add(b);
                    map.computeIfAbsent(b, ignored -> new HashSet<>()).add(a);
                }
                return map;
            } catch (IOException | RuntimeException ex) {
                throw new IllegalStateException("Invalid Bingo progress exclusions", ex);
            }
        }
        static final int FALLBACK = readPool("infinity_base_goals", "C").size();

        private static List<String> readPool(String name, String tier) {
            String resource = "/data/infinity_bingo/yet-another-minecraft-bingo/tierlists/" + name + ".tierlist.json";
            try (var stream = BingoDistribution.class.getResourceAsStream(resource)) {
                if (stream == null) return List.of();
                var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                List<String> ids = new ArrayList<>();
                for (var item : root.getAsJsonObject().getAsJsonArray(tier)) ids.add(item.getAsString());
                return List.copyOf(ids);
            } catch (IOException | RuntimeException ex) {
                org.slf4j.LoggerFactory.getLogger("gameplay").error("Cannot read goal catalogue " + name, ex);
                return List.of();
            }
        }

        private static List<Identifier> readRequired() {
            try (var stream = BingoDistribution.class.getResourceAsStream("/infinity/bingo_bac_goals.json")) {
                if (stream == null) return List.of();
                var root = JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
                var ids = new ArrayList<Identifier>();
                for (var goal : root.getAsJsonObject().getAsJsonArray("goals")) {
                    String original = goal.getAsJsonObject().get("id").getAsString();
                    Identifier id = privateId(original);
                    ids.add(id);
                    if (original.startsWith("structure:")) {
                        for (var key : goal.getAsJsonObject().getAsJsonArray("structures")) {
                            if (STRUCTURES.putIfAbsent(key.getAsString(), id) != null) {
                                throw new IllegalArgumentException("Repeated structure " + key);
                            }
                        }
                    }
                }
                return List.copyOf(ids);
            } catch (IOException | RuntimeException ex) {
                org.slf4j.LoggerFactory.getLogger("gameplay").error("Cannot read BAC goal catalogue", ex);
                return List.of();
            }
        }
    }

    static Identifier privateId(String original) {
        String[] key = original.split(":", 2);
        String prefix = switch (key[0]) {
            case "blazeandcave" -> "";
            case "minecraft" -> "vanilla/";
            case "structure" -> "structure/";
            default -> throw new IllegalArgumentException(original);
        };
        return Identifier.fromNamespaceAndPath("infinity_bingo", "bac/" + prefix + key[1]);
    }

    public static Identifier structureGoal(String vanillaName) {
        return Bac.STRUCTURES.get(vanillaName);
    }

    public static void excludeConflicts(Set<String> excluded, String selected) {
        Set<String> conflicts = Bac.CONFLICTS.get(selected);
        if (conflicts != null) excluded.addAll(conflicts);
    }

    public static int poolSize(boolean full) {
        return full ? Bac.MAIN : Bac.FALLBACK;
    }

    /** Intersect the default vanilla D pool with this version's catalogue.
     * Do not resurrect manually removed items or discard third-party objectives. */
    public static boolean allowedSingleItem(String id) {
        if (!id.startsWith("minecraft:") || Bac.SINGLE_ITEMS.isEmpty()) {
            return !RetiredGoalGuard.isRetiredObjective(id);
        }
        return Bac.SINGLE_ITEMS.contains(id);
    }

    static boolean includesGoal(Identifier id) {
        return Bac.REQUIRED.contains(id);
    }

    static List<Identifier> requiredAdvancements() {
        return Bac.REQUIRED;
    }

    public static boolean hasPack(MinecraftServer server) {
        if (server == null || Bac.REQUIRED.isEmpty()) return false;
        var advancements = server.getAdvancements();
        for (Identifier id : Bac.REQUIRED) {
            if (advancements.get(id) == null) return false;
        }
        return true;
    }

    public static String filter(int[] counts, boolean bac) {
        // Only use additional, distinct tasks when the base list alone would run out.
        StringBuilder filter = new StringBuilder("+infinity_all_items ");
        filter.append(bac ? "+infinity_relay_goals" : "+infinity_base_goals");
        if (counts[0] > 15) filter.append(" +infinity_more_copper");
        if (counts[1] > 9) filter.append(" +infinity_more_random");
        if (counts[2] > 11) filter.append(" +infinity_more_fixed");
        return filter.append(" -unobtainable").toString();
    }
}
