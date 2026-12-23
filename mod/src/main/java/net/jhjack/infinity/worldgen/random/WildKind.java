package net.jhjack.infinity.worldgen.random;

import java.util.function.LongFunction;

/** Natural features with independent generators. Variants and material swaps are not entries. */
enum WildKind {
    NEEDLE_ISLE(FloatingTerrain::new, false),
    BOULDER_DRIFT(FloatingTerrain::new, false),
    WINDOW_ROCK(FloatingTerrain::new, false),
    SHELF_MESA(FloatingTerrain::new, false),
    SPLIT_RIDGE(FloatingTerrain::new, false),
    TUFA_TOWERS(FloatingTerrain::new, false),
    CRATER(FloatingTerrain::new, false),
    GEODE(FloatingTerrain::new, false),
    ICEBERG(FloatingTerrain::new, false),
    ROCK_BRIDGE(FloatingTerrain::new, false),
    BALANCE(FloatingTerrain::new, false),
    RIFT_PLATES(FloatingTerrain::new, false),
    BASALT_FAN(FloatingTerrain::new, false),

    WATERLILY(SkyFlora::new, false),
    DANDELION(SkyFlora::new, false),
    FERN(SkyFlora::new, false),
    AGAVE(SkyFlora::new, false),
    PITCHER(SkyFlora::new, false),
    POD(SkyFlora::new, false),
    CATKIN(SkyFlora::new, false),
    BROMELIAD(SkyFlora::new, false),
    GRAPES(SkyFlora::new, false),
    LOTUS_ROOT(SkyFlora::new, false),
    WILLOW_ROOT(SkyFlora::new, false),
    BURDOCK(SkyFlora::new, false),
    SPORANGIA(SkyFlora::new, false),

    HAIRLINE(SkyThreads::new, false),
    ZIGZAG(SkyThreads::new, false),
    BRAID(SkyThreads::new, false),
    KNOT(SkyThreads::new, false),
    STREAMER(SkyThreads::new, false),
    LOOPS(SkyThreads::new, false),
    FAN_WEB(SkyThreads::new, false),
    CORKSCREW(SkyThreads::new, false),
    RIPPLE(SkyThreads::new, false),
    MAGNET(SkyThreads::new, false),
    PENDULUM(SkyThreads::new, false),
    CROSSWIND(SkyThreads::new, false),
    RANDOM_WALK(SkyThreads::new, false),

    RIBCAGE(SkyRemains::new, false),
    SPINE(SkyRemains::new, false),
    AMMONITE(SkyRemains::new, false),
    CLAW(SkyRemains::new, false),
    TUSKS(SkyRemains::new, false),
    SCUTE(SkyRemains::new, false),
    FEATHER(SkyRemains::new, false),
    WING(SkyRemains::new, false),
    ANTLER(SkyRemains::new, false),
    JAW(SkyRemains::new, false),
    TRACK(SkyRemains::new, false),
    TRILOBITE(SkyRemains::new, false),
    VERTEBRA(SkyRemains::new, false),

    STORM_CLOUD(SkyWeather::new, false),
    TORNADO(SkyWeather::new, false),
    LIGHTNING(SkyWeather::new, false),
    BREAKER(SkyWeather::new, false),
    AURORA(SkyWeather::new, false),
    SUNDOG(SkyWeather::new, false),
    CIRRUS(SkyWeather::new, false),
    DUST(SkyWeather::new, false),
    GEYSER(SkyWeather::new, false),
    FOAM(SkyWeather::new, false),
    SNOW_CORNICE(SkyWeather::new, false),
    WHIRLPOOL(SkyWeather::new, false),
    SPLASH(SkyWeather::new, false),

    SEA_FAN(SkyReef::new, false),
    MEDUSA(SkyReef::new, false),
    ANEMONE(SkyReef::new, false),
    STARFISH(SkyReef::new, false),
    BIVALVE(SkyReef::new, false),
    KELP(SkyReef::new, false),
    URCHIN(SkyReef::new, false),
    TUBE_SPONGE(SkyReef::new, false),
    BRAIN_CORAL(SkyReef::new, false),
    LIONFISH(SkyReef::new, false),
    NAUTILUS(SkyReef::new, false),
    BARNACLE(SkyReef::new, false),
    RAY(SkyReef::new, false),

    HOO_DOOS(StonePatch::new, true),
    SPLINTERS(StonePatch::new, true),
    TERRACES(StonePatch::new, true),
    BOMB(StonePatch::new, true),
    RIBBONS(StonePatch::new, true),
    BLADE_KARST(StonePatch::new, true),
    ERRATIC(StonePatch::new, true),
    VENT(StonePatch::new, true),
    DROPSTONE(StonePatch::new, true),
    BRAIDED_DELTA(StonePatch::new, true),
    MUD_CRACK(StonePatch::new, true),
    STONE_WAVE(StonePatch::new, true),
    QUARTZ_ROSE(StonePatch::new, true),

    REEDS(Understory::new, true),
    CLOVER(Understory::new, true),
    SUNBURST(Understory::new, true),
    CREEPER(Understory::new, true),
    CONE(Understory::new, true),
    CURL(Understory::new, true),
    HAIR_GRASS(Understory::new, true),
    PINCUSHION(Understory::new, true),
    CALABASH(Understory::new, true),
    BELLFLOWER(Understory::new, true),
    TOADSTOOL(Understory::new, true),
    SHOOT(Understory::new, true),
    SPIDER_LILY(Understory::new, true);

    static final WildKind[] SKY = java.util.Arrays.stream(values()).filter(k -> !k.local).toArray(WildKind[] ::new);
    static final WildKind[] PATCH = java.util.Arrays.stream(values()).filter(k -> k.local).toArray(WildKind[] ::new);
    final boolean local;
    private final LongFunction<WildGrowth> builder;

    WildKind(LongFunction<WildGrowth> builder, boolean local) {
        this.builder = builder;
        this.local = local;
    }

    Growth.Model build(long seed, int radius, int height) {
        var g = builder.apply(seed);
        g.grow(this);
        return g.finish(radius, height);
    }
}
