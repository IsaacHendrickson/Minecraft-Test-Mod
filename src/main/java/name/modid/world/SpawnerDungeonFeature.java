package name.modid.world;

import com.mojang.serialization.MapCodec;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * World generation for the spawner dungeons. Checks the spot is deep enough underground and mostly
 * solid rock, then hands over to {@link DungeonBuilder}.
 */
public record SpawnerDungeonFeature() implements Feature {
	public static final SpawnerDungeonFeature INSTANCE = new SpawnerDungeonFeature();
	public static final MapCodec<SpawnerDungeonFeature> CODEC = MapCodec.unit(INSTANCE);

	// ----- Numbers you can tweak -----
	/** Blocks of ground the dungeon needs above its roof. */
	private static final int MIN_COVER = 6;
	/** Most of the sampled spots must be solid, so dungeons don't hang in huge caves. */
	private static final float MIN_SOLID = 0.6f;

	@Override
	public MapCodec<SpawnerDungeonFeature> codec() {
		return CODEC;
	}

	@Override
	public boolean place(WorldGenLevel level, ChunkGenerator chunkGenerator, RandomSource random, BlockPos origin) {
		// Centre the dungeon on the chunk so it stays inside the area world generation may write to.
		int chunkX = origin.getX() & ~15;
		int chunkZ = origin.getZ() & ~15;
		BlockPos corner = new BlockPos(chunkX + 8 - DungeonBuilder.SIZE / 2, origin.getY(), chunkZ + 8 - DungeonBuilder.SIZE / 2);
		if (!goodSpot(level, corner)) {
			return false;
		}
		DungeonBuilder.build(level, random, corner);
		return true;
	}

	private static boolean goodSpot(WorldGenLevel level, BlockPos corner) {
		int y = corner.getY();
		// Pits reach about 12 below the base floor; rooms reach about 14 above it.
		if (y - 14 <= level.getMinY()) {
			return false;
		}
		int solid = 0;
		int total = 0;
		for (int i = 0; i <= 4; i++) {
			for (int j = 0; j <= 4; j++) {
				int x = corner.getX() + i * (DungeonBuilder.SIZE - 1) / 4;
				int z = corner.getZ() + j * (DungeonBuilder.SIZE - 1) / 4;
				if (level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z) < y + 14 + MIN_COVER) {
					return false;
				}
				for (int dy = 1; dy <= 7; dy += 3) {
					BlockState state = level.getBlockState(new BlockPos(x, y + dy, z));
					total++;
					if (!state.isAir() && state.getFluidState().isEmpty()) {
						solid++;
					}
				}
			}
		}
		return solid >= total * MIN_SOLID;
	}
}
