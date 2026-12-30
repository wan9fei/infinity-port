package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;

import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.trading.MerchantOffers;

/** Narrow a generic advancement to one achievable interaction for this snapshot. */
final class ActivityContext {
    private ActivityContext() {}

    private static final String BAC = "^infinity_bingo:bac/";
    static final String NEST = "$occupied_nest";
    static final String QUOTE = "$trade_cost";
    static final String OUR_ALLAY = "$our_allay";
    private static final List<String> GIVEAWAYS = List.of("dirt", "cobblestone", "cobbled_deepslate", "netherrack",
            "stone", "sand", "gravel", "rotten_flesh", "wheat_seeds", "snowball", "stick", "clay_ball", "flint");

    // Vanilla 26.3 advancement/adventure/kill_a_mob.json. The MONSTER category
    // also contains non-qualifying entities and misses some qualifying ones.
    private static final List<String> HOSTILES = List.of("!zombie", "!blaze", "!bogged", "!breeze", "!camel_husk",
            "!cave_spider", "!creaking", "!creeper", "!drowned", "!elder_guardian", "!ender_dragon", "!enderman",
            "!endermite", "!evoker", "!ghast", "!guardian", "!hoglin", "!husk", "!magma_cube", "!parched",
            "!phantom", "!piglin", "!piglin_brute", "!pillager", "!ravager", "!shulker", "!silverfish", "!skeleton",
            "!slime", "!spider", "!stray", "!vex", "!vindicator", "!witch", "!wither", "!wither_skeleton", "!zoglin",
            "!zombie_horse", "!zombie_nautilus", "!zombie_villager", "!zombified_piglin");
    private static final Map<String, String> PAIRS = Map.of(
            "chicken", "feeding_the_chickens", "sheep", "mary_had_a_little_lamb",
            "goat", "billy_the_kid", "turtle", "hey_look_mom", "camel", "hump_day",
            "rabbit", "theyre_breeding_like_rabbits", "bee", "ya_like_jazz", "armadillo", "farmadillo",
            "frog", "frog_family", "horse", "foal_play");
    private static Input choices(int n, String... items) { return new Input(List.of(items), n, false); }
    private static final Map<String, Input> MORE_PAIRS = Map.ofEntries(
            Map.entry("cow", of("wheat", 2)), Map.entry("mooshroom", of("wheat", 2)),
            Map.entry("pig", choices(2, "carrot", "potato", "beetroot")),
            Map.entry("fox", choices(2, "sweet_berries", "glow_berries")),
            Map.entry("cat", choices(2, "cod", "salmon")), Map.entry("ocelot", choices(2, "cod", "salmon")),
            Map.entry("llama", of("hay_block", 2)), Map.entry("axolotl", of("tropical_fish_bucket", 2)),
            Map.entry("hoglin", of("crimson_fungus", 2)), Map.entry("strider", of("warped_fungus", 2)),
            Map.entry("sniffer", of("torchflower_seeds", 2)),
            Map.entry("donkey", choices(2, "golden_carrot", "golden_apple", "enchanted_golden_apple")));
    private static final List<Activity> TAME = List.of(
            at("$tame_horse"), at("$tame_donkey"), at("$tame_mule"), at("$tame_llama"),
            at("$tame_wolf", one("bone")), at("$tame_cat", choices(1, "cod", "salmon")),
            at("$tame_parrot", choices(1, "wheat_seeds", "melon_seeds", "pumpkin_seeds", "beetroot_seeds", "torchflower_seeds", "pitcher_pod")),
            at("$tame_nautilus", choices(1, "pufferfish", "pufferfish_bucket")),
            at("$tame_zombie_nautilus", choices(1, "pufferfish", "pufferfish_bucket")));
    private static final List<Activity> DISGUISES = List.of(
            at("!zombie", tool("zombie_head")), at("!creeper", tool("creeper_head")),
            at("!skeleton", tool("skeleton_skull")), at("!wither_skeleton", tool("wither_skeleton_skull")),
            at("!piglin", tool("piglin_head")));

    private static Activity at(String key, Input... items) {
        return new Activity(List.of(key), List.of(items), "");
    }

    static Activity resolve(String goal, Activity base, View view, Routes routes) {
        return switch (goal) {
            case "^minecraft:husbandry/breed_an_animal" -> breed(base, view, routes);
            case "^minecraft:husbandry/tame_an_animal" -> choose(TAME, base, view, false);
            case "^minecraft:adventure/kill_a_mob" -> new Activity(HOSTILES, List.of(), "");
            case "^minecraft:adventure/trade", BAC + "vanilla/adventure/trade" -> trade(view);
            case BAC + "monsters/camouflage" -> choose(DISGUISES, DISGUISES.getFirst(), view, true);
            case BAC + "animal/cowboy" -> at("$tame_horse");
            case BAC + "animal/are_we_there_yet" -> at("$tame_donkey");
            case BAC + "adventure/allayance" -> allay(view, false);
            case BAC + "vanilla/husbandry/allay_deliver_item_to_player", "^minecraft:husbandry/allay_deliver_item_to_player" ->
                    allay(view, true);
            case BAC + "vanilla/nether/ride_strider", "^minecraft:nether/ride_strider" ->
                    view.blocks().containsKey("$saddled_strider")
                            ? at("$saddled_strider", tool("warped_fungus_on_a_stick"))
                            : at("$mountable_strider", tool("warped_fungus_on_a_stick"), one("saddle"));
            case BAC + "adventure/slenderman" -> {
                if (view.blocks().containsKey("$named_enderman")) yield at("$named_enderman");
                if (view.has("$named_tag") || !view.sources("$named_tag").isEmpty())
                    yield at("!enderman", one("$named_tag"));
                if (!view.has("name_tag")) yield base;
                if (view.blocks().containsKey("anvil")) yield at("anvil", one("name_tag"), tool("$xp"));
                yield at("anvil", one("name_tag"), tool("anvil"), tool("$xp"));
            }
            default -> BreedingPairs.remainingFood(base, view);
        };
    }

    /** Only use internal aliases for lookup. The HUD needs the real entity ID for glow. */
    static String subject(String key) {
        if (key.startsWith("$tame_")) return "!" + key.substring(6);
        if (key.startsWith("$merchant_")) return "!" + key.substring(10);
        return switch (key) {
            case "$adult_piglin" -> "!piglin";
            case "$adult_sulfur_cube" -> "!sulfur_cube";
            case "$named_enderman" -> "!enderman";
            case "$saddled_strider", "$mountable_strider" -> "!strider";
            case OUR_ALLAY, "$free_allay" -> "!allay";
            case "$jockey" -> "!spider";
            case NEST -> "bee_nest";
            default -> key;
        };
    }

    private static Activity allay(View view, boolean delivery) {
        if (delivery && !view.sources(OUR_ALLAY).isEmpty()) {
            // Our helper may already be returning an item. Otherwise, its
            // held stack (including potion type) determines the missing copy.
            String held = view.sources(OUR_ALLAY).getFirst().contents();
            if (held.isEmpty()) return at(OUR_ALLAY);
            if (view.has(held) || !view.blocks().containsKey("$free_allay")) return at(OUR_ALLAY, one(held));
        }
        int required = delivery ? 2 : 1;
        String selected = "dirt";
        int score = Integer.MIN_VALUE;
        for (String candidate : GIVEAWAYS) {
            int owned = view.count(candidate);
            int rank = owned >= required ? 100 + owned : !view.sources(candidate).isEmpty() ? 10 + owned : owned;
            if (rank > score) {
                selected = candidate;
                score = rank;
            }
        }
        return at("$free_allay", of(selected, required));
    }

    static boolean breedingSpecies(String animal) {
        return PAIRS.containsKey(animal) || MORE_PAIRS.containsKey(animal);
    }

    private static Activity breed(Activity base, View view, Routes routes) {
        var known = new java.util.ArrayList<Activity>();
        for (String key : view.blocks().keySet()) {
            if (!key.startsWith("$pair_")) continue;
            String animal = key.substring(6);
            String id = PAIRS.get(animal);
            if (id != null) {
                var specific = routes.activity(BAC + "animal/" + id);
                if (specific != null) known.add(BreedingPairs.remainingFood(specific, view));
            } else {
                Input food = MORE_PAIRS.get(animal);
                if (food != null) known.add(BreedingPairs.remainingFood(at(key, food), view));
            }
        }
        return choose(known, base, view, false);
    }

    // Food and a pair must belong to the same route. For rare heads, owning
    // the right disguise takes precedence even if the victim is not here yet.
    private static Activity choose(List<Activity> choices, Activity fallback, View view, boolean rare) {
        Activity best = fallback;
        int rank = Integer.MAX_VALUE;
        double distance = Double.POSITIVE_INFINITY;
        for (Activity a : choices) {
            var pos = view.blocks().get(a.encounters().getFirst());
            if (pos == null && !rare) continue;
            int need = 0;
            boolean local = false;
            if (!a.items().isEmpty()) {
                var food = a.items().getFirst();
                need = food.count();
                for (String key : food.options()) {
                    need -= view.count(key);
                    local |= !view.sources(key).isEmpty();
                }
            }
            int score = (need <= 0 ? 0 : local ? 2 : 4) + (pos == null ? 1 : 0);
            double d = pos == null ? Double.POSITIVE_INFINITY : view.distance(pos);
            if (score < rank || score == rank && d < distance) {
                best = a;
                distance = d;
                rank = score;
            }
        }
        return best;
    }

    private static Activity trade(View view) {
        var quote = view.sources(QUOTE);
        if (quote.isEmpty())
            return new Activity(List.of("$merchant_villager", "$merchant_wandering_trader"), List.of(), "");
        return new Activity(List.of("$merchant_" + quote.getFirst().source().substring(1)),
                quote.stream().map(p -> of(p.contents(), p.yield())).toList(), "");
    }

    /** Capture one real, available price. Never read or create a village's unrolled trades. */
    static List<Point> quote(BlockPos pos, String mob, MerchantOffers offers, Map<String, Integer> bag) {
        int least = Integer.MAX_VALUE;
        List<Point> selected = List.of();
        for (int i = 0; i < Math.min(32, offers.size()); i++) {
            var offer = offers.get(i);
            if (offer.isOutOfStock() || !offer.getItemCostA().components().isEmpty()
                    || offer.getItemCostB().isPresent() && !offer.getItemCostB().get().components().isEmpty()) continue;
            var a = offer.getCostA();
            var b = offer.getCostB();
            if (a.isEmpty()) continue;
            String first = RunItems.id(a.getItem());
            String second = b.isEmpty() ? "" : RunItems.id(b.getItem());
            int count = a.getCount(), other = b.getCount();
            if (first.equals(second)) {
                count += other;
                other = 0;
            }
            int missing = Math.max(0, count - bag.getOrDefault(first, 0))
                    + Math.max(0, other - bag.getOrDefault(second, 0));
            if (missing >= least) continue;
            var price = new Point(pos, mob, Action.PROGRESS, "", count, first);
            selected = other == 0 ? List.of(price)
                    : List.of(price, new Point(pos, mob, Action.PROGRESS, "", other, second));
            least = missing;
            if (least == 0) break;
        }
        return selected;
    }
}
