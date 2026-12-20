package name.modid.test;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.hurtingprojectile.LargeFireball;
import net.minecraft.world.phys.AABB;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import name.modid.entity.GiantBlaze;
import name.modid.entity.ModEntities;

public class GiantBlazeGameTest {
	@GameTest(maxTicks = 300)
	public void bossFight(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
		GiantBlaze boss = ModEntities.GIANT_BLAZE.create(level, EntitySpawnReason.MOB_SUMMONED);
		boss.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
		level.addFreshEntity(boss);
		System.out.println("GBT size=" + boss.getBbWidth() + "x" + boss.getBbHeight() + " eye=" + boss.getEyeHeight());
		int[] fireballs = {0};
		net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
			if (entity instanceof LargeFireball) {
				fireballs[0]++;
				System.out.println("GBT large fireball spawned at dy=" + (entity.getY() - boss.getY()) + " tick " + helper.getTick());
			}
		});
		helper.onEachTick(() -> {
			if (boss.getTarget() != null && helper.getTick() % 20 == 0) {
				System.out.println("GBT sight=" + boss.hasLineOfSight(boss.getTarget()) + " boss y=" + boss.getY() + " target y=" + boss.getTarget().getY());
			}
		});

		helper.startSequence().thenIdle(20).thenExecute(() -> {
			System.out.println("GBT ring=" + boss.getRing().size());
			for (Blaze b : boss.getRing()) {
				System.out.println("GBT  blaze dist=" + Math.sqrt(b.distanceToSqr(boss.getX(), b.getY(), boss.getZ()))
						+ " dy=" + (b.getY() - boss.getY()));
			}
			helper.assertTrue(boss.getRing().size() == GiantBlaze.RING_SIZE, "ring size " + boss.getRing().size());
			Blaze first = boss.getRing().get(0);
			float hp = first.getHealth();
			first.hurtServer(level, level.damageSources().inWall(), 5.0f);
			System.out.println("GBT ring blaze in wall took " + (hp - first.getHealth()));
			helper.assertTrue(first.getHealth() == hp, "ring blaze suffocated");
			Zombie target = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.MOB_SUMMONED);
			// High above the test arena, whose walls block the boss's view.
			boss.snapTo(boss.getX(), boss.getY() + 80, boss.getZ(), 0, 0);
			boss.setNoAi(false);
			target.snapTo(boss.getX() + 10, boss.getY(), boss.getZ(), 0, 0);
			target.setNoGravity(true);
			target.setNoAi(true);
			helper.onEachTick(() -> target.setHealth(target.getMaxHealth()));
			level.addFreshEntity(target);
			boss.setTarget(target);
		}).thenIdle(200).thenExecute(() -> {
			System.out.println("GBT ring after blasts=" + boss.getRing().size() + " boss hp=" + boss.getHealth() + " target=" + boss.getTarget());
			helper.assertTrue(fireballs[0] > 0, "no explosive fireballs");
		}).thenSucceed();
	}
}
