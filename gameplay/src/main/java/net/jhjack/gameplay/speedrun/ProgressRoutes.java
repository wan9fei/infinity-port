package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;

import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;

/** Prerequisites only. Vanilla and the Bingo data pack remain the sole judges of completion. */
final class ProgressRoutes {
    private ProgressRoutes() {}

    static final String BOGGED = "!bogged";
    static final String POISON_ARROW = "tipped_arrow#poison";
    static final Input POISON_ARROWS = new Input(List.of(POISON_ARROW,
            "tipped_arrow#long_poison", "tipped_arrow#strong_poison"), 1, false);
    static final Input LAUNCHER = new Input(List.of("bow", "crossbow"), 1, true);
    static final Input ARROWS = new Input(List.of("arrow", "spectral_arrow", "tipped_arrow"), 1, false);
    static final String TWO_BIRDS = "^minecraft:adventure/two_birds_one_arrow";
    static final String PILLAGER = "^minecraft:adventure/whos_the_pillager_now";

    static void install(Routes r) {
        breed(r, "feeding_the_chickens", "chicken", food(ItemTags.CHICKEN_FOOD));
        breed(r, "mary_had_a_little_lamb", "sheep", food(ItemTags.SHEEP_FOOD));
        breed(r, "billy_the_kid", "goat", food(ItemTags.GOAT_FOOD));
        breed(r, "hey_look_mom", "turtle", food(ItemTags.TURTLE_FOOD));
        breed(r, "hump_day", "camel", food(ItemTags.CAMEL_FOOD));
        breed(r, "theyre_breeding_like_rabbits", "rabbit", food(ItemTags.RABBIT_FOOD));
        breed(r, "ya_like_jazz", "bee", food(ItemTags.BEE_FOOD));
        breed(r, "farmadillo", "armadillo", food(ItemTags.ARMADILLO_FOOD));
        breed(r, "frog_family", "frog", food(ItemTags.FROG_FOOD));
        breed(r, "foal_play", "horse", new Input(List.of("golden_carrot", "golden_apple", "enchanted_golden_apple"), 2, false));
        guide(r, "animal/what_a_piece_of_junk", "water", tool("fishing_rod"));
        guide(r, "animal/cowboy", "!horse");
        guide(r, "animal/are_we_there_yet", "!donkey");

        guide(r, "monsters/blast_shield", "!creeper", tool("shield"));
        guide(r, "monsters/controlled_detonation", "!creeper", tag(ItemTags.CREEPER_IGNITERS, 1));
        guide(r, "monsters/ooh_baby", "$baby_zombie");
        guide(r, "monsters/ricochet_swoop", "!phantom", tool("shield"));
        guide(r, "monsters/tele_morph", "", one("ender_pearl"));
        guide(r, "monsters/trampoline", "slime_block");
        poisonDart(r);
        guide(r, "monsters/spider_skeleton", "$jockey");
        // The specific head must match the victim. Do not recommend killing an arbitrary mob.
        guide(r, "monsters/camouflage", "$disguise");
        guide(r, "adventure/i_am_ravager_hear_me_roar", "!ravager", tool("shield"));
        guide(r, "adventure/riot_shield", "!pillager", tool("shield"));
        guide(r, "adventure/the_shielding", "!vindicator", tool("shield"));
        guide(r, "adventure/from_under_your_feet", "", one("wind_charge"),
                tag(TagKey.create(Registries.ITEM, Identifier.withDefaultNamespace("trapdoors")), 1));
        guide(r, "adventure/slenderman", "!enderman", one("name_tag"));
        guide(r, "adventure/allayance", "!allay");
        guide(r, "adventure/rekt", "!iron_golem");
        guide(r, "weaponry/a_snowballs_chance_in_hell", "!blaze", one("snowball"));
        guide(r, "weaponry/pig_fishing_tournament", "!pig", tool("fishing_rod"));
        guide(r, "weaponry/revenge", "!creeper", one("tnt"));
        guide(r, "weaponry/shield_luck", "", tool("shield"));
        guide(r, "mining/aww_it_broke", "", tool("$damageable"));
        guide(r, "mining/dripstone_drop", "pointed_dripstone");
        guide(r, "mining/punching_bag", "$adult_sulfur_cube", tag(ItemTags.SULFUR_CUBE_SWALLOWABLE, 1));
        guide(r, "mining/shriek_forever_after", "sculk_shrieker");
        guide(r, "biomes/moskstraumen", "water", one("conduit"));
        guide(r, "biomes/welcome_to_neverland", "$baby_animal", one("golden_dandelion"));
        guide(r, "nether/fire_blast_shield", "!ghast", tool("shield"));
        guide(r, "nether/hot_reels", "!strider", tool("fishing_rod"));
        guide(r, "nether/im_in_lava_with_you", "lava");
        guide(r, "nether/the_nethers_shield", "!blaze", tool("shield"));

        brew(r, "a_weak_brew", "weakness");
        brew(r, "medic", "healing");
        brew(r, "performance_enhancing_drugs", "swiftness");
        brew(r, "secret_of_the_ooze", "oozing");
        brew(r, "super_strength", "strength");

        guide(r, "vanilla/adventure/avoid_vibration", "sculk_sensor|calibrated_sculk_sensor");
        shooting(r);
        guide(r, "vanilla/adventure/trade", "!villager|!wandering_trader");
        guide(r, "vanilla/adventure/who_needs_rockets", "", one("wind_charge"));
        guide(r, "vanilla/husbandry/allay_deliver_item_to_player", "!allay");
        guide(r, "vanilla/husbandry/fishy_business", "water", tool("fishing_rod"));
        var boats = tag(ItemTags.BOATS, 1).options().stream()
                .filter(key -> !key.endsWith("_chest_boat") && !key.endsWith("_chest_raft")).toList();
        guide(r, "vanilla/husbandry/ride_a_boat_with_a_goat", "!goat", new Input(boats, 1, false));
        guide(r, "vanilla/nether/distract_piglin", "$adult_piglin", tag(ItemTags.PIGLIN_LOVED, 1));
        guide(r, "vanilla/nether/ride_strider", "!strider", tool("warped_fungus_on_a_stick"), one("saddle"));
        guide(r, "vanilla/story/enchant_item", "enchanting_table", tool("$enchantable"), one("lapis_lazuli"), tool("$xp"));

        // Other entries of infinity_base_goals use the vanilla advancement ID.
        guide(r, "minecraft:story/deflect_arrow", "", tool("shield"));
        guide(r, "minecraft:adventure/kill_a_mob", "!zombie");
        guide(r, "minecraft:husbandry/breed_an_animal", "$pair_cow", of("wheat", 2));
        guide(r, "minecraft:husbandry/tame_an_animal", "$tame_wolf", one("bone"));
        guide(r, "minecraft:husbandry/silk_touch_nest", "$occupied_nest", tool(SILK));
        r.activity("minecraft:nether/brew_potion", new Activity(List.of(), List.of(), "potion#awkward"));
    }

    static void shooting(Routes r) {
        guide(r, "vanilla/adventure/shoot_arrow", "", ARROWS, LAUNCHER);
        guide(r, "minecraft:adventure/two_birds_one_arrow", "$pair_phantom", ARROWS, tool("$piercing"));
        guide(r, "minecraft:adventure/whos_the_pillager_now", "!pillager", ARROWS, tool("crossbow"));
    }

    static Activity resolve(String goal, Activity base, RunPlanner.View view) {
        var at = base.encounters();
        if (base.items().contains(ARROWS)) {
            boolean piercing = goal.equals(TWO_BIRDS);
            String loaded = piercing ? "$charged_piercing" : "$charged_arrow";
            if (view.has(loaded)) return new Activity(at, List.of(tool(loaded)), "");
            if (piercing && !view.has("$piercing") && view.sources("$piercing").isEmpty()) {
                if (view.has("$plain_crossbow") || !view.has("crossbow")) {
                    var items = new java.util.ArrayList<Input>();
                    items.add(ARROWS);
                    items.add(tool(view.has("$plain_crossbow") ? "$plain_crossbow" : "crossbow"));
                    if (view.has("$plain_crossbow") || view.has("$piercing_book")) {
                        items.add(one("$piercing_book"));
                        if (view.has("$piercing_book") && !view.blocks().containsKey("anvil")) items.add(tool("anvil"));
                        if (view.has("$piercing_book") && !view.has("$xp")) items.add(tool("$xp"));
                    }
                    return new Activity(at, items, "");
                }
            }
        }
        if (base.items().contains(POISON_ARROWS) && view.has("$charged_poison"))
            return new Activity(at, List.of(tool("$charged_poison")), "");
        if (goal.endsWith("/enchant_item") && !view.blocks().containsKey("enchanting_table")) {
            var items = new java.util.ArrayList<>(base.items());
            items.add(tool("enchanting_table"));
            return new Activity(at, items, "");
        }
        if (goal.endsWith("/trampoline") || goal.endsWith("/dripstone_drop")) {
            String block = at.getFirst();
            if (!view.blocks().containsKey(block)) return new Activity(List.of(), List.of(one(block)), "");
        }
        if (goal.endsWith("/moskstraumen")) {
            if (view.blocks().containsKey("$active_conduit"))
                return new Activity(List.of("$active_conduit"), List.of(), "");
            var items = new java.util.ArrayList<Input>();
            if (!view.blocks().containsKey("conduit")) items.add(one("conduit"));
            items.add(new Input(List.of("prismarine", "prismarine_bricks", "dark_prismarine", "sea_lantern"), 16, false));
            return new Activity(at, items, "");
        }
        if (goal.equals("^minecraft:nether/brew_potion")) {
            // Any potion counts. Prefer a reagent already on the player.
            String brew = view.has("fermented_spider_eye") ? "weakness"
                    : view.has("potion#awkward") && view.has("sugar") ? "swiftness"
                    : view.has("potion#awkward") && view.has("blaze_powder") ? "strength" : "awkward";
            return new Activity(at, List.of(), "potion#" + brew);
        }
        return base;
    }

    static void poisonDart(Routes r) {
        // The advancement checks the potion on the projectile, not the firing weapon.
        guide(r, "monsters/poison_dart", "", POISON_ARROWS, LAUNCHER);
        for (String arrow : POISON_ARROWS.options())
            r.add(arrow, 8, Action.CRAFT, "crafting_table", 0, one(lingering(arrow)), of("arrow", 8));
    }

    private static String lingering(String arrow) {
        return arrow.replace("tipped_arrow#", "lingering_potion#");
    }

    /** Only pursue one fallback potion chain. A ready batch beats an uncertain mob drop. */
    static String craftVariant(RunPlanner.View view) {
        for (String arrow : POISON_ARROWS.options()) if (view.has(lingering(arrow))) return arrow;
        for (String arrow : POISON_ARROWS.options()) if (!view.sources(lingering(arrow)).isEmpty()) return arrow;
        return POISON_ARROW;
    }

    static boolean readyToCraft(RunPlanner.View view, String arrow) {
        return view.station("crafting_table") && view.count("arrow") >= 8 && view.has(lingering(arrow));
    }

    static String example(Input input) {
        if (input.options().size() > 1)
            for (String key : List.of("arrow", "gold_ingot", "flint_and_steel", "oak_trapdoor", "oak_boat",
                    "wheat_seeds", "carrot", "dandelion", "golden_carrot", "cobblestone", "stone"))
                if (input.options().contains(key)) return key;
        return input.options().getFirst();
    }

    private static void guide(Routes r, String id, String encounters, Input... items) {
        r.activity(id, new Activity(encounters.isEmpty() ? List.of() : List.of(encounters.split("[|]")), List.of(items), ""));
    }

    private static void breed(Routes r, String id, String mob, Input food) {
        guide(r, "animal/" + id, "$pair_" + mob, food);
    }

    private static Input food(TagKey<Item> tag) { return tag(tag, 2); }
    private static Input tag(TagKey<Item> tag, int count) {
        var values = BuiltInRegistries.ITEM.get(tag)
                .map(list -> list.stream().map(entry -> RunItems.id(entry.value())).toList()).orElse(List.of());
        return new Input(values.isEmpty() ? List.of("$unavailable") : values, count, false);
    }

    private static void brew(Routes r, String id, String potion) {
        r.activity("potion/" + id, new Activity(List.of(), List.of(), "potion#" + potion));
    }
}
