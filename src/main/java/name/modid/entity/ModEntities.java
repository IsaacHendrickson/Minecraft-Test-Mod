package name.modid.entity;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.level.levelgen.Heightmap;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityType;

import name.modid.TestMod;

public final class ModEntities {
	public static final ResourceKey<EntityType<?>> SAND_WURM_KEY =
			ResourceKey.create(Registries.ENTITY_TYPE, TestMod.id("sand_wurm"));

	public static final EntityType<SandWurm> SAND_WURM = Registry.register(
			BuiltInRegistries.ENTITY_TYPE,
			SAND_WURM_KEY,
			FabricEntityType.Builder.createMob(SandWurm::new, MobCategory.MONSTER, mob -> mob
							.spawnPlacement(SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, SandWurm::checkSpawnRules)
							.defaultAttributes(SandWurm::createAttributes))
					.sized(1.2f, 1.0f)
					.eyeHeight(0.6f)
					.clientTrackingRange(8)
					.build(SAND_WURM_KEY));

	public static final ResourceKey<EntityType<?>> GIANT_BLAZE_KEY =
			ResourceKey.create(Registries.ENTITY_TYPE, TestMod.id("giant_blaze"));

	public static final EntityType<GiantBlaze> GIANT_BLAZE = Registry.register(
			BuiltInRegistries.ENTITY_TYPE,
			GIANT_BLAZE_KEY,
			FabricEntityType.Builder.createMob(GiantBlaze::new, MobCategory.MONSTER, mob -> mob
							.defaultAttributes(GiantBlaze::createAttributes))
					.sized(GiantBlaze.WIDTH, GiantBlaze.HEIGHT)
					.eyeHeight(GiantBlaze.HEIGHT - GiantBlaze.WIDTH * 0.5f)
					.fireImmune()
					.clientTrackingRange(10)
					.build(GIANT_BLAZE_KEY));

	private ModEntities() {
	}

	public static void initialize() {
		// Calling this loads the class, which registers everything above.
		GiantBlaze.initialize();
	}
}
