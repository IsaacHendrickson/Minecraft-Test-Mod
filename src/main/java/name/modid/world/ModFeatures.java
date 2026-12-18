package name.modid.world;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;

import name.modid.TestMod;

/**
 * Registers the spawner dungeon feature type.
 *
 * <p>The dungeons replace vanilla's monster rooms: data/minecraft/worldgen/placed_feature/monster_room.json
 * and monster_room_deep.json are overridden to place {@code test-mod:spawner_dungeon} instead, and set how
 * rare the dungeons are and at what heights. You can also spawn one with
 * {@code /place feature test-mod:spawner_dungeon}.
 */
public final class ModFeatures {
	private ModFeatures() {
	}

	public static void initialize() {
		Registry.register(BuiltInRegistries.FEATURE_TYPE, TestMod.id("spawner_dungeon"), SpawnerDungeonFeature.CODEC);
	}
}
