package net.jhjack.gameplay.speedrun;

import static net.jhjack.gameplay.speedrun.Routes.Action;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.jhjack.gameplay.bingo.BingoDistribution;
import net.jhjack.gameplay.mixin.bingo.VillagerOffersAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.AgeableWaterCreature;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.animal.fish.WaterAnimal;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.creaking.Creaking;
import net.minecraft.world.entity.monster.cubemob.SulfurCube;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BeehiveBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.jspecify.annotations.Nullable;

/** Main-thread, nearest-first scan of already loaded chunks. Never ask the generator for data. */
final class SceneScan {
    static final int RANGE = 14;
    private static final int HEIGHT = 9;
    private static final Direction[] SIDES = Direction.values();
    private static final List<BlockPos> OFFSETS = offsets(RANGE, HEIGHT);
    private final Map<String, List<RunPlanner.Point>> points = new HashMap<>();
    // A point keeps the same immutable BlockPos instance through planning. Identity
    // distinguishes two entities even when they stand in the same block.
    final Map<BlockPos, Integer> entityIds = new IdentityHashMap<>();
    final Map<String, Integer> boxContents = new HashMap<>();
    final BreedingPairs breedingPairs = new BreedingPairs();
    private final Map<String, BlockPos> blocks = new HashMap<>();
    private final Map<BlockState, BlockPos> closest = new IdentityHashMap<>();
    // Only inspect duplicates of a known, exposed source. Give up rather than
    // label a common buried state scarce when either probe budget runs out.
    private static final class Sample {
        int visible = 1;
        int probes;
        final String shearKey;

        Sample(String shearKey) { this.shearKey = shearKey; }
    }
    private final Map<BlockState, Sample> samples = new IdentityHashMap<>();
    private int extraProbes = 768;
    private final Map<String, Integer> shearSites = new HashMap<>();

    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private final BlockPos.MutableBlockPos neighbour = new BlockPos.MutableBlockPos();
    private final Map<BlockState, BlockPos> placed = new IdentityHashMap<>();
    private final FarmSites farms = new FarmSites();
    private @Nullable BlockPos occupiedNest;
    private final List<BlockPos> shulkers = new ArrayList<>();
    private record ScannedBox(BlockPos pos, ShulkerBoxBlockEntity box, ShulkerStock stock, int tick) {}
    private final List<ScannedBox> scannedBoxes = new ArrayList<>();
    private int nextBox, stackBudget = 1024;
    private final PlacedBlocks builds;
    private final ServerLevel level;
    private final BlockPos origin;
    private BlockPos now;
    private final HarvestIndex loot;
    private int index;

    SceneScan(ServerPlayer player, HarvestIndex loot) {
        this.level = player.level();
        this.builds = PlacedBlocks.in(level);
        this.origin = player.blockPosition();
        this.now = origin;
        this.loot = loot;
    }

    private static List<BlockPos> offsets(int radius, int height) {
        var out = new ArrayList<BlockPos>();
        for (int y = -height; y <= height; y++)
            for (int z = -radius; z <= radius; z++)
                for (int x = -radius; x <= radius; x++)
                    if (x*x + y*y + z*z <= radius*radius) out.add(new BlockPos(x, y, z));
        out.sort(Comparator.comparingDouble(p -> p.distSqr(BlockPos.ZERO)));
        return List.copyOf(out);
    }

    boolean stale(ServerPlayer player) {
        return player.level() != level || origin.distSqr(player.blockPosition()) > 16 * 16;
    }

    private static @Nullable LevelChunk loaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    static boolean exposed(ServerLevel level, BlockPos pos, BlockPos.MutableBlockPos other) {
        for (Direction side : SIDES) {
            other.setWithOffset(pos, side);
            var chunk = loaded(level, other);
            if (chunk == null) continue; // unknown is not evidence of exposure
            var s = chunk.getBlockState(other);
            if (s.isAir() || !s.isCollisionShapeFullBlock(level, other)) return true;
        }
        return false;
    }

    private static String shearKey(BlockState state) {
        if (state.is(Blocks.PUMPKIN)) return "pumpkin";
        if (state.hasProperty(BlockStateProperties.LEVEL_HONEY)
                && state.getValue(BlockStateProperties.LEVEL_HONEY) == 5) return "bee_nest#full";
        return "";
    }

    /** Bound CPU time as well as volume, especially on a server with several teams. */
    boolean step(long deadline) {
        int end = Math.min(index + 2600, OFFSETS.size());
        for (; index < end; index++) {
            if ((index & 127) == 0 && System.nanoTime() >= deadline) return false;
            cursor.setWithOffset(origin, OFFSETS.get(index));
            if (level.isOutsideBuildHeight(cursor)) continue;
            var chunk = loaded(level, cursor);
            if (chunk == null) continue;
            var state = chunk.getBlockState(cursor);
            if (state.isAir()) continue;
            farms.observe(level, chunk, cursor, state);
            // Vanilla asks for exactly three bees inside a natural nest. Honey level
            // and block state alone cannot establish occupancy.
            if (occupiedNest == null && state.is(Blocks.BEE_NEST) && occupied(chunk, cursor))
                occupiedNest = cursor.immutable();
            // Same-colour boxes with identical facings can have entirely different
            // contents. Do this before both state deduplication and placed-block filtering.
            if (state.getBlock() instanceof ShulkerBoxBlock && shulkers.size() < 32
                    && level.getWorldBorder().isWithinBounds(cursor)
                    && chunk.getBlockEntity(cursor, LevelChunk.EntityCreationType.CHECK) instanceof ShulkerBoxBlockEntity box
                    && ShulkerStock.readable(box) && !box.isEmpty() && exposed(level, cursor, neighbour))
                shulkers.add(cursor.immutable());
            Sample sample = samples.get(state);
            if (sample != null) {
                // A harvest may need more than the eight sources used for
                // ranking. Keep counting real shear sites up to one stack.
                boolean shear = !sample.shearKey.isEmpty();
                if (sample.visible == 0 || sample.visible >= (shear ? 64 : RunPlanner.SAMPLE_LIMIT)) continue;
                if (extraProbes == 0 || sample.probes == (shear ? 96 : 32)) {
                    sample.visible = 0;
                    continue;
                }
                extraProbes--;
                sample.probes++;
                if (level.getWorldBorder().isWithinBounds(cursor) && exposed(level, cursor, neighbour)) {
                    if (shear) shearSites.merge(sample.shearKey, 1, Integer::sum);
                    if (!builds.contains(cursor, state.getBlock())) sample.visible++;
                }
                continue;
            }
            if (state.getDestroySpeed(level, cursor) < 0
                    || !level.getWorldBorder().isWithinBounds(cursor)) continue;
            if (!exposed(level, cursor, neighbour)) continue;
            // Placed pumpkins and hives can be sheared as well as wild ones.
            String shearKey = shearKey(state);
            if (!shearKey.isEmpty()) shearSites.merge(shearKey, 1, Integer::sum);
            // Keep looking past a nearer placed copy for a genuine source of the same block.
            if (builds.contains(cursor, state.getBlock())) {
                if (!placed.containsKey(state)) placed.put(state, cursor.immutable());
            } else {
                closest.put(state, cursor.immutable());
                samples.put(state, new Sample(shearKey));
            }
        }
        if (index < OFFSETS.size()) return false;
        // Component and nested-bundle checks can be expensive in a storage
        // room. Share the same tick deadline as the block scan, one box at a time.
        while (nextBox < shulkers.size() && stackBudget > 0) {
            if (System.nanoTime() >= deadline) return false;
            BlockPos pos = shulkers.get(nextBox++);
            var box = accessibleBox(pos);
            if (box == null) continue;
            var stock = new ShulkerStock();
            stackBudget = stock.read(box, stackBudget);
            scannedBoxes.add(new ScannedBox(pos, box, stock, level.getServer().getTickCount()));
        }
        return true;
    }

    void point(String key, BlockPos pos, String subject, Action action, String tool, int yield) {
        point(key, pos, subject, action, tool, yield, "");
    }

    private void point(String key, BlockPos pos, String subject, Action action, String tool, int yield, String item) {
        point(key, pos, subject, action, tool, yield, item, 0);
    }

    private void point(String key, BlockPos pos, String subject, Action action, String tool, int yield, String item, int supply) {
        var list = points.computeIfAbsent(key, ignored -> new ArrayList<>());
        for (int i = 0; i < list.size(); i++) {
            var old = list.get(i);
            if (!old.tool().equals(tool) || old.action() != action) continue;
            // Box contents are stock, not a sample of nearby drops. Keep the
            // exact quantity and position of each accessible box separately.
            if (action == Action.TAKE && !old.pos().equals(pos)) continue;
            // Same product and harvest capability, but potentially a different
            // block state or yield. Do not count two loot pools at one position twice.
            int total = old.pos().equals(pos) ? Math.max(old.visible(), supply) : old.visible() + supply;
            if (now.distSqr(pos) < now.distSqr(old.pos()))
                list.set(i, new RunPlanner.Point(pos, subject, action, tool, yield, item, total));
            else if (total != old.visible())
                list.set(i, new RunPlanner.Point(old.pos(), old.source(), action, tool, old.yield(), old.contents(), total));
            return;
        }
        list.add(new RunPlanner.Point(pos, subject, action, tool, yield, item, supply));
    }

    private void remember(String key, BlockPos pos) {
        blocks.merge(key, pos, (a, b) -> now.distSqr(a) <= now.distSqr(b) ? a : b);
    }

    private boolean occupied(LevelChunk chunk, BlockPos pos) {
        return level.getWorldBorder().isWithinBounds(pos)
                && chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) instanceof BeehiveBlockEntity nest
                && nest.getOccupantCount() == 3 && exposed(level, pos, neighbour);
    }

    RunPlanner.View finish(ServerPlayer player, Map<String, Integer> bag, boolean needsStructures) {
        return finish(player, bag, needsStructures, null);
    }

    RunPlanner.View finish(ServerPlayer player, Map<String, Integer> bag, boolean needsStructures,
                           @Nullable DimensionSurvey survey) {
        now = player.blockPosition();
        prune(closest);
        prune(placed);
        if (survey != null) survey.merge(now, closest);
        indexShulkers();
        if (occupiedNest != null) {
            var chunk = loaded(level, occupiedNest);
            if (chunk != null && chunk.getBlockState(occupiedNest).is(Blocks.BEE_NEST) && occupied(chunk, occupiedNest))
                remember(ActivityContext.NEST, occupiedNest);
        }
        // Know whether a crop is mature before a closer wild seedling can
        // displace it in the one-collection-point-per-item map.
        indexFarms(placed);
        indexFarms(closest);
        farms.finish(level, blocks);
        indexBlocks(placed, true);
        indexBlocks(closest, false);
        return finishEntities(player, bag, needsStructures, survey);
    }

    private void prune(Map<BlockState, BlockPos> states) {
        states.entrySet().removeIf(entry -> {
            var pos = entry.getValue();
            var chunk = loaded(level, pos);
            return chunk == null || chunk.getBlockState(pos) != entry.getKey() || !exposed(level, pos, neighbour);
        });
    }

    private void indexFarms(Map<BlockState, BlockPos> states) {
        for (var entry : states.entrySet()) {
            var state = entry.getKey();
            var pos = entry.getValue();
            if (FarmSites.mature(state)) {
                remember(FarmSites.harvest(RunItems.block(state.getBlock())), pos);
            } else if (FarmSites.crop(state) || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.PALE_MOSS_BLOCK)) {
                // The outer survey can supply a crop or moss beyond the close scan.
                var chunk = loaded(level, pos);
                if (chunk != null) farms.observe(level, chunk, pos, state);
            }
        }
    }

    private @Nullable ShulkerBoxBlockEntity accessibleBox(BlockPos pos) {
        var chunk = loaded(level, pos);
        if (chunk == null || !level.getWorldBorder().isWithinBounds(pos)
                || !(chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK) instanceof ShulkerBoxBlockEntity box)
                || !ShulkerStock.readable(box) || !exposed(level, pos, neighbour)) return null;
        var state = chunk.getBlockState(pos);
        if (!(state.getBlock() instanceof ShulkerBoxBlock)) return null;
        var facing = state.getValue(ShulkerBoxBlock.FACING);
        if (box.isClosed() && (loaded(level, pos.relative(facing)) == null
                || !level.noCollision(ShulkerStock.lid(pos, facing)))) return null;
        return box;
    }

    private void indexShulkers() {
        for (var entry : scannedBoxes) {
            var pos = entry.pos;
            if (now.distSqr(pos) > RANGE * RANGE || Math.abs(now.getY() - pos.getY()) > HEIGHT) continue;
            // Earlier slices may be stale. Never issue a TAKE for a replaced,
            // moved or emptied box. Changed boxes return on the next scan.
            if (entry.tick != level.getServer().getTickCount() && (accessibleBox(pos) != entry.box
                    || !entry.stock.current(entry.box))) continue;
            String source = RunItems.block(entry.box.getBlockState().getBlock());
            entry.stock.offer((key, item, count) -> {
                boxContents.merge(key, count, Integer::sum);
                point(key, pos, source, Action.TAKE, "", count, item);
            });
        }
    }

    private void indexBlocks(Map<BlockState, BlockPos> states, boolean built) {
        for (var entry : states.entrySet()) {
            var state = entry.getKey();
            var pos = entry.getValue();
            String block = RunItems.block(state.getBlock());
            if (state.is(Blocks.WATER) || state.is(Blocks.LAVA)) {
                if (state.getFluidState().isSource()) remember(block, pos);
                continue;
            }
            remember(block, pos);
            if (state.is(Blocks.CONDUIT)) {
                var chunk = loaded(level, pos);
                if (chunk != null && chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK)
                        instanceof net.minecraft.world.level.block.entity.ConduitBlockEntity core && core.isActive())
                    remember("$active_conduit", pos);
            }
            if (state.is(BlockTags.ANVIL)) remember("anvil", pos);
            if (state.hasProperty(BlockStateProperties.LEVEL_HONEY)
                    && state.getValue(BlockStateProperties.LEVEL_HONEY) == 5) remember("bee_nest#full", pos);
            // Placed substrates may still be stripped, waxed, grown or used as stations.
            if (!FarmSites.collect(state, built || builds.contains(pos, state.getBlock()), block, blocks)) continue;
            if (state.is(BlockTags.PLANKS)) point("$planks", pos, block, Action.COLLECT, "", 1);
            if (state.is(BlockTags.LOGS)) point("$log", pos, block, Action.COLLECT, "", 1);
            var drops = loot.drops(state.getBlock());
            var sample = built ? null : samples.get(state);
            int count = sample == null ? 0 : sample.visible;
            for (var drop : drops) {
                if (!drop.applies(state)) continue;
                int amount = FarmSites.minimum(state, drop, drops);
                point(drop.item(), pos, block, state.requiresCorrectToolForDrops() ? Action.MINE : Action.COLLECT,
                        drop.tool(), amount, "", count * amount);
            }
        }
    }

    private RunPlanner.View finishEntities(ServerPlayer player, Map<String, Integer> bag, boolean needsStructures,
                                          @Nullable DimensionSurvey survey) {
        for (var item : level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(RANGE))) {
            // /give spawns an unpickable one-tick visual clone. Regular drops can also
            // be locked briefly. Only point at items a runner can actually pick up now.
            if (item.isRemoved() || item.hasPickUpDelay() || item.getItem().isEmpty()) continue;
            var id = RunItems.key(item.getItem());
            var pos = entityPosition(entityIds, item.blockPosition(), item.getId());
            point(id, pos, id, Action.PICK_UP, "", item.getItem().getCount());
            if (id.startsWith("tipped_arrow#"))
                point("tipped_arrow", pos, id, Action.PICK_UP, "", item.getItem().getCount(), id);
            ProgressTools.each(item.getItem(), key -> point(key, pos, id, Action.PICK_UP, "", 1, id));
            if (item.getItem().is(net.minecraft.tags.ItemTags.LOGS))
                point("$log", pos, id, Action.PICK_UP, "", item.getItem().getCount());
            if (item.getItem().is(net.minecraft.tags.ItemTags.PLANKS))
                point("$planks", pos, id, Action.PICK_UP, "", item.getItem().getCount());
        }
        boolean seenPhantom = false;
        AbstractVillager trader = null;
        BlockPos traderPos = null;
        RunPlanner.Point xpTarget = null;
        double xpDistance = Double.POSITIVE_INFINITY;
        boolean mobDrops = level.getGameRules().get(GameRules.MOB_DROPS);
        for (var entity : level.getEntitiesOfClass(LivingEntity.class, player.getBoundingBox().inflate(32))) {
            if (!entity.isAlive() || entity instanceof ServerPlayer) continue;
            String mob = "!" + RunItems.key(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
            var pos = entityPosition(entityIds, entity.blockPosition(), entity.getId());
            point(mob, pos, mob, Action.KILL, "", 1);
            if (mobDrops && player.distanceToSqr(entity) < xpDistance && experienceTarget(entity, player)) {
                xpDistance = player.distanceToSqr(entity);
                xpTarget = new RunPlanner.Point(pos, mob, Action.KILL, "", 1);
            }
            remember(mob, pos);
            if (entity instanceof AbstractVillager candidate && tradable(candidate, player)
                    && (traderPos == null || now.distSqr(pos) < now.distSqr(traderPos))) {
                trader = candidate;
                traderPos = pos;
            }
            if (mob.equals("!enderman") && entity.hasCustomName() && entity.getName().getString().equals("Slenderman"))
                remember("$named_enderman", pos);
            if (mob.equals("!piglin") && !entity.isBaby()) remember("$adult_piglin", pos);
            if (mob.equals("!strider") && !entity.isBaby() && (!entity.isVehicle() || player.getVehicle() == entity))
                remember(entity.getItemBySlot(EquipmentSlot.SADDLE).isEmpty() ? "$mountable_strider" : "$saddled_strider", pos);
            if (entity instanceof Allay helper) {
                if (!helper.hasItemInHand()) remember("$free_allay", pos);
                else if (helper.getBrain().getMemory(MemoryModuleType.LIKED_PLAYER).filter(player.getUUID()::equals).isPresent()
                        && helper.getBrain().getMemory(MemoryModuleType.LIKED_NOTEBLOCK_POSITION).isEmpty()) {
                    remember(ActivityContext.OUR_ALLAY, pos);
                    String held = helper.getInventory().isEmpty() ? RunItems.key(helper.getMainHandItem()) : "";
                    point(ActivityContext.OUR_ALLAY, pos, mob, Action.PROGRESS, "", 1, held);
                }
            }
            if (entity instanceof SulfurCube cube && !cube.isBaby() && !cube.hasBodyItem() && !cube.isPrimed())
                remember("$adult_sulfur_cube", pos);
            if (mob.equals("!phantom")) {
                if (seenPhantom) remember("$pair_phantom", blocks.get(mob));
                seenPhantom = true;
            }
            if (entity instanceof Zombie zombie && zombie.isBaby()) remember("$baby_zombie", pos);
            if (entity instanceof Animal animal) {
                if (animal.isBaby()) remember("$baby_animal", pos);
                boolean wild = animal instanceof AbstractHorse horse && !horse.isTamed()
                        || animal instanceof TamableAnimal tame && !tame.isTame();
                if (wild && !animal.isBaby()) remember("$tame_" + mob.substring(1), pos);
                // AbstractHorse.canParent also requires full health and no riders.
                if (!wild && (!(animal instanceof AbstractHorse) || !animal.isVehicle()
                        && !animal.isPassenger() && animal.getHealth() >= animal.getMaxHealth())) {
                    breedingPairs.observe(mob, pos, animal.getId(), player.distanceToSqr(animal), animal.getAge(),
                            animal.canFallInLove(), animal.isInLove() && animal.getLoveCause() == player);
                }
            }
            if (mob.equals("!spider")
                    && entity.getPassengers().stream().anyMatch(e -> e.getType().builtInRegistryHolder().is(EntityTypeTags.SKELETONS)))
                remember("$jockey", pos);
            if (mobDrops && !entity.isBaby() && !entity.hasCustomName() && !entity.isInvulnerable())
                potentialDrops(mob, pos);
            if (entity instanceof Sheep sheep && sheep.readyForShearing()) {
                String wool = sheep.getColor().getName() + "_wool";
                point(wool, pos, mob, Action.SHEAR, "shears", 1);
            }
        }
        breedingPairs.finish(blocks);
        if (xpTarget != null) points.put("$xp", List.of(xpTarget));
        if (trader != null) {
            String type = RunItems.key(BuiltInRegistries.ENTITY_TYPE.getKey(trader.getType()));
            remember("$merchant_" + type, traderPos);
            if (trader instanceof VillagerOffersAccess access) {
                var offers = access.infinityGameplay$existingOffers();
                if (offers != null && !offers.isEmpty())
                    points.put(ActivityContext.QUOTE, ActivityContext.quote(traderPos, "!" + type, offers, bag));
            }
        }
        if (needsStructures) structures();
        return new RunPlanner.View(bag, points, blocks, now, survey == null ? Map.of() : survey.terrain(loot),
                mobDrops, player.position(), shearSites);
    }

    static BlockPos entityPosition(Map<BlockPos, Integer> ids, BlockPos pos, int id) {
        // Even a shared position object (e.g. BlockPos.ZERO) must have one identity per entity.
        if (ids.putIfAbsent(pos, id) != null) {
            pos = new BlockPos(pos.getX(), pos.getY(), pos.getZ());
            ids.put(pos, id);
        }
        return pos;
    }

    private static boolean tradable(AbstractVillager trader, ServerPlayer player) {
        if (trader.isBaby() || trader.isSleeping() || trader.isTrading() && trader.getTradingPlayer() != player) return false;
        if (trader instanceof Villager v) {
            var job = v.getVillagerData().profession();
            if (job.is(VillagerProfession.NONE) || job.is(VillagerProfession.NITWIT)) return false;
        }
        if (trader instanceof VillagerOffersAccess access) {
            var offers = access.infinityGameplay$existingOffers();
            if (offers != null) {
                for (int i = 0; i < Math.min(32, offers.size()); i++) if (!offers.get(i).isOutOfStock()) return true;
                return false;
            }
        }
        return true;
    }

    // getExperienceReward rolls the entity's RNG. Filter candidates without
    // sampling a kill or consuming randomness in the live world.
    static boolean experienceTarget(LivingEntity entity, ServerPlayer player) {
        return (entity instanceof Enemy || entity instanceof Animal || entity instanceof WaterAnimal
                || entity instanceof AgeableWaterCreature)
                && !(entity instanceof Creaking)
                && entity.isAlive() && entity.shouldDropExperience() && !entity.wasExperienceConsumed()
                && !entity.isInvulnerable() && !entity.hasCustomName() && !entity.isAlliedTo(player)
                && entity != player.getVehicle() && !entity.isVehicle()
                && !(entity instanceof TamableAnimal pet && pet.isTame())
                && !(entity instanceof AbstractHorse horse && horse.isTamed());
    }

    // Common vanilla loot is a chance, never an inventory credit. Avoid exotic rare drops,
    // named mobs and breeding targets. Special kills still come from the actual Bingo card.
    private void potentialDrops(String mob, BlockPos pos) {
        for (var product : possibleLoot(mob)) point(product, pos, mob, Action.HUNT, "", 1);
    }

    static List<String> possibleLoot(String mob) {
        return switch (mob) {
            case "!skeleton", "!stray" -> List.of("bone", "arrow");
            // Vanilla 26.3 rolls 0–1 poison arrows for a player kill. The other arrows are ordinary.
            case ProgressRoutes.BOGGED -> List.of("bone", "arrow", ProgressRoutes.POISON_ARROW);
            case "!wither_skeleton" -> List.of("bone", "coal");
            case "!zombie", "!husk", "!drowned" -> List.of("rotten_flesh");
            case "!spider", "!cave_spider" -> List.of("string", "spider_eye");
            case "!creeper" -> List.of("gunpowder");
            case "!enderman" -> List.of("ender_pearl");
            case "!blaze" -> List.of("blaze_rod");
            case "!shulker" -> List.of("shulker_shell");
            case "!slime" -> List.of("slime_ball");
            case "!magma_cube" -> List.of("magma_cream");
            case "!breeze" -> List.of("breeze_rod");
            case "!phantom" -> List.of("phantom_membrane");
            case "!squid" -> List.of("ink_sac");
            case "!glow_squid" -> List.of("glow_ink_sac");
            case "!cow", "!mooshroom" -> List.of("leather", "beef");
            case "!chicken" -> List.of("feather", "chicken");
            case "!pig" -> List.of("porkchop");
            case "!sheep" -> List.of("mutton");
            default -> List.of();
        };
    }

    private void structures() {
        var registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
        Set<StructureStart> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            var chunk = level.getChunkSource().getChunkNow((origin.getX() >> 4) + dx, (origin.getZ() >> 4) + dz);
            if (chunk == null) continue;
            for (var entry : chunk.getAllReferences().entrySet()) {
                var key = registry.getKey(entry.getKey());
                if (key == null || !key.getNamespace().equals("minecraft")) continue;
                var goal = BingoDistribution.structureGoal(key.getPath());
                if (goal == null) continue;
                var refs = entry.getValue().iterator();
                while (refs.hasNext()) {
                    long id = refs.nextLong();
                    var startChunk = level.getChunkSource().getChunkNow(ChunkPos.getX(id), ChunkPos.getZ(id));
                    if (startChunk == null) continue;
                    var start = startChunk.getStartForStructure(entry.getKey());
                    if (start == null || !start.isValid() || !seen.add(start)) continue;
                    for (var piece : start.getPieces()) {
                        var center = piece.getBoundingBox().getCenter();
                        if (origin.distSqr(center) < 64 * 64 && loaded(level, center) != null)
                            point("^" + goal, center, "^" + goal, Action.VISIT, "", 1);
                    }
                }
            }
        }
    }
}
