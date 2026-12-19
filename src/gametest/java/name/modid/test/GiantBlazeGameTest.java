package name.modid.test;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.projectile.hurtingprojectile.SmallFireball;
import net.minecraft.world.phys.AABB;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import name.modid.entity.GiantBlaze;
import name.modid.entity.ModEntities;

public class GiantBlazeGameTest {
	@GameTest(maxTicks = 400)
	public void bossFight(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos at = helper.absolutePos(new BlockPos(2, 2, 2));
		GiantBlaze boss = ModEntities.GIANT_BLAZE.create(level, EntitySpawnReason.MOB_SUMMONED);
		boss.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
		level.addFreshEntity(boss);
		Blaze dummy = EntityTypes.BLAZE.create(level, EntitySpawnReason.MOB_SUMMONED);
		System.out.println("GBT difficulty=" + level.getDifficulty() + " size=" + boss.getBbWidth() + "x" + boss.getBbHeight()
				+ " scale=" + boss.getScale() + " hp=" + boss.getHealth());

		helper.startSequence().thenIdle(20).thenExecute(() -> {
			System.out.println("GBT ring=" + boss.getRing().size() + " alive=" + boss.isAlive());
			for (Blaze b : boss.getRing()) {
				System.out.println("GBT  blaze dist=" + Math.sqrt(b.distanceToSqr(boss.getX(), b.getY(), boss.getZ()))
						+ " dy=" + (b.getY() - boss.getY()) + " tags=" + b.entityTags());
			}
			helper.assertTrue(boss.getRing().size() == GiantBlaze.RING_SIZE, "ring size " + boss.getRing().size());
			double x0 = boss.getRing().get(0).getX();
			helper.runAfterDelay(5, () -> System.out.println("GBT moved=" + (boss.getRing().get(0).getX() - x0)));
		}).thenIdle(10).thenExecute(() -> {
			float before = boss.getHealth();
			boss.hurtServer(level, level.damageSources().generic(), 10.0f);
			System.out.println("GBT shielded hit took " + (before - boss.getHealth()));
			helper.assertTrue(Math.abs(before - boss.getHealth() - 2.0f) < 0.6f, "shield didn't cut damage");
			for (Blaze b : boss.getRing()) {
				b.kill(level);
			}
		}).thenIdle(12).thenExecute(() -> {
			float before = boss.getHealth();
			boss.hurtServer(level, level.damageSources().generic(), 10.0f);
			System.out.println("GBT open hit took " + (before - boss.getHealth()) + " ring=" + boss.getRing().size());
			helper.assertTrue(before - boss.getHealth() > 5.0f, "no full damage without ring");
			boss.setHealth(100.0f);
			boss.setTarget(dummy);
			dummy.snapTo(boss.getX() + 6, boss.getY(), boss.getZ(), 0, 0);
			level.addFreshEntity(dummy);
			System.out.println("GBT angry=" + boss.isAngry());
			int[] most = {0};
			helper.onEachTick(() -> {
				int n = level.getEntitiesOfClass(SmallFireball.class, new AABB(boss.blockPosition()).inflate(40)).size();
				if (n > most[0]) {
					most[0] = n;
					System.out.println("GBT fireballs now " + n + " at tick " + helper.getTick());
				}
			});
		}).thenIdle(170).thenExecute(() -> {
			int fireballs = level.getEntitiesOfClass(SmallFireball.class, new AABB(boss.blockPosition()).inflate(40)).size();
			System.out.println("GBT fireballs=" + fireballs + " target=" + boss.getTarget());
			boss.kill(level);
		}).thenIdle(30).thenExecute(() -> {
			System.out.println("GBT dead removed=" + boss.isRemoved());
		}).thenSucceed();
	}
}
