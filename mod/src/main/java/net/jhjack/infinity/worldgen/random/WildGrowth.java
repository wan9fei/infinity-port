package net.jhjack.infinity.worldgen.random;

abstract class WildGrowth extends Growth {
    WildGrowth(long seed) {
        super(seed);
    }
    abstract void grow(WildKind kind);
}
