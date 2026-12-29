package me.everyone.oculusai.movement;

/** Blocks around a player. Implementations must be cheap to query repeatedly for the same position. */
public interface Terrain {

    Cell cell(int x, int y, int z);

    /** Lava spreads and pushes faster in the Nether. */
    default boolean fastLava() {
        return false;
    }
}
