package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.*;
import static net.jhjack.gameplay.speedrun.Routes.Input.*;
import static net.jhjack.gameplay.speedrun.RunPlanner.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.jhjack.gameplay.VanillaTestItems;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import org.junit.jupiter.api.Test;

class ActivityContextTest {
    private final Map<String, Integer> bag = new HashMap<>();
    private final Map<String, BlockPos> scene = new HashMap<>();
    private final Map<String, List<Point>> sources = new HashMap<>();
    private final Routes routes = new Routes();
    private final View view = new View(bag, sources, scene, BlockPos.ZERO);
    private static final BlockPos NEAR = BlockPos.ZERO.east();
    private static final BlockPos FAR = NEAR.east();

    private Activity plan(String id) {
        var base = new Activity(List.of("fallback"), List.of(), "");
        return ActivityContext.resolve("^" + id, base, view, routes);
    }

    @Test void breedOneSpeciesAtATimeAndCreditMixedFood() {
        var chicken = new Activity(List.of("$pair_chicken"), List.of(of("wheat_seeds", 2)), "");
        routes.activity("animal/feeding_the_chickens", chicken);
        scene.put("$pair_chicken", NEAR);
        scene.put("$pair_pig", FAR);
        scene.put("!cow", NEAR);
        bag.putAll(Map.of("wheat", 2, "potato", 1, "carrot", 1));
        var pig = plan("minecraft:husbandry/breed_an_animal");
        assertEquals("$pair_pig", pig.encounters().getFirst());
        assertEquals(2, pig.items().getFirst().count());
        assertTrue(pig.items().getFirst().options().containsAll(List.of("potato", "carrot")));
        bag.put("wheat_seeds", 2);
        assertSame(chicken, plan("minecraft:husbandry/breed_an_animal"));
        assertEquals("$pair_chicken", ActivityContext.subject("$pair_chicken"));
    }

    @Test void tamingUsesWildTargetsAndDoesNotDemandFoodForRiding() {
        String id = "minecraft:husbandry/tame_an_animal";
        scene.put("!horse", NEAR);
        scene.put("$tame_wolf", FAR);
        assertEquals(List.of(one("bone")), plan(id).items());
        scene.put("$tame_horse", NEAR);
        assertTrue(plan(id).items().isEmpty());
        assertEquals("!horse", ActivityContext.subject(plan(id).encounters().getFirst()));
        assertEquals("$tame_donkey", plan("infinity_bingo:bac/animal/are_we_there_yet").encounters().getFirst());
    }

    @Test void disguiseTracksMatchingVictimAndOnlyOneHead() {
        String id = "infinity_bingo:bac/monsters/camouflage";
        scene.put("!zombie", NEAR);
        scene.put("!skeleton", FAR);
        bag.putAll(Map.of("skeleton_skull", 1, "dragon_head", 1));
        assertEquals(List.of("!skeleton"), plan(id).encounters());
        assertEquals(List.of(tool("skeleton_skull")), plan(id).items());
        scene.remove("!skeleton");
        assertEquals(List.of("!skeleton"), plan(id).encounters());
        bag.put("zombie_head", 1);
        assertEquals(List.of("!zombie"), plan(id).encounters());
    }

    @Test void exactNameOnTargetBeatsPreparedOrPlainNameTag() {
        String id = "infinity_bingo:bac/adventure/slenderman";
        bag.put("name_tag", 1);
        scene.put("anvil", NEAR);
        assertEquals(List.of("anvil"), plan(id).encounters());
        bag.put("$named_tag", 1);
        assertEquals(List.of(one("$named_tag")), plan(id).items());
        scene.put("$named_enderman", FAR);
        assertTrue(plan(id).items().isEmpty());
        assertEquals("!enderman", ActivityContext.subject(plan(id).encounters().getFirst()));
    }

    @Test void qualifiedEncountersUseRealHudIds() {
        var hostiles = plan("minecraft:adventure/kill_a_mob").encounters();
        assertTrue(hostiles.containsAll(List.of("!zombie", "!spider", "!parched")));
        assertFalse(hostiles.contains("!wolf"));
        assertEquals("bee_nest", ActivityContext.subject(ActivityContext.NEST));
        assertEquals("!piglin", ActivityContext.subject("$adult_piglin"));
        assertEquals("!sulfur_cube", ActivityContext.subject("$adult_sulfur_cube"));
        assertEquals("!spider", ActivityContext.subject("$jockey"));
    }

    @Test void bothTradeIdsUseTheSameAvailableOfferWithoutInventingAnEmeraldPrice() {
        VanillaTestItems.bootstrap();
        String vanilla = "minecraft:adventure/trade";
        String wrapper = "infinity_bingo:bac/vanilla/adventure/trade";
        assertTrue(plan(vanilla).items().isEmpty());
        assertEquals("!villager", ActivityContext.subject(plan(vanilla).encounters().getFirst()));
        var offers = new MerchantOffers();
        offers.add(new MerchantOffer(new ItemCost(Items.CARROT), new ItemStack(Items.EMERALD), 0, 1, 0));
        offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, 6), new ItemStack(Items.APPLE), 1, 1, 0));
        offers.add(new MerchantOffer(new ItemCost(Items.WHEAT, 20), Optional.of(new ItemCost(Items.POTATO, 2)),
                new ItemStack(Items.EMERALD), 2, 1, 0));
        bag.put("wheat", 19);
        sources.put(ActivityContext.QUOTE, ActivityContext.quote(NEAR, "!wandering_trader", offers, bag));
        assertEquals(plan(vanilla), plan(wrapper));
        assertEquals("!wandering_trader", ActivityContext.subject(plan(vanilla).encounters().getFirst()));
        assertEquals(List.of(of("wheat", 20), of("potato", 2)), plan(vanilla).items());
        bag.put("emerald", 6);
        sources.put(ActivityContext.QUOTE, ActivityContext.quote(NEAR, "!villager", offers, bag));
        assertEquals(List.of(of("emerald", 6)), plan(vanilla).items());
        assertEquals(0, offers.get(1).getUses());
    }

    @Test void allayUsesOneCheapStackOrMatchesAnExistingHelper() {
        String give = "infinity_bingo:bac/adventure/allayance";
        String delivery = "infinity_bingo:bac/vanilla/husbandry/allay_deliver_item_to_player";
        bag.put("diamond", 40);
        assertEquals(List.of(one("dirt")), plan(give).items());
        bag.put("gravel", 7);
        assertEquals(List.of(one("gravel")), plan(give).items());
        assertEquals(List.of(of("gravel", 2)), plan(delivery).items());
        sources.put(ActivityContext.OUR_ALLAY, List.of(new Point(NEAR, "!allay", Action.PROGRESS, "", 1, "apple")));
        assertEquals(List.of(one("apple")), plan(delivery).items());
        sources.put(ActivityContext.OUR_ALLAY, List.of(new Point(NEAR, "!allay", Action.PROGRESS, "", 1, "")));
        assertTrue(plan(delivery).items().isEmpty());
    }

    @Test void saddledStriderOnlyNeedsASteeringRod() {
        String id = "infinity_bingo:bac/vanilla/nether/ride_strider";
        assertTrue(plan(id).items().contains(one("saddle")));
        scene.put("$saddled_strider", NEAR);
        assertEquals(List.of(tool("warped_fungus_on_a_stick")), plan(id).items());
        assertEquals("!strider", ActivityContext.subject(plan(id).encounters().getFirst()));
    }
}
