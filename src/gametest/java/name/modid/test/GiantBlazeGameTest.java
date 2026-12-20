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
		helper.onEachTick(() -> {
			int n = level.getEntitiesOfClass(LargeFireball.class, new AABB(at).inflate(40)).size();
			if (n > fireballs[0]) {
				fireballs[0] = n;
				System.out.println("GBT large fireballs " + n + " at tick " + helper.getTick());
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
			target.snapTo(boss.getX() + 12, boss.getY(), boss.getZ(), 0, 0);
			helper.onEachTick(() -> target.setHealth(target.getMaxHealth()));
			level.addFreshEntity(target);
			boss.setTarget(target);
		}).thenIdle(200).thenExecute(() -> {
			System.out.println("GBT ring after blasts=" + boss.getRing().size() + " boss hp=" + boss.getHealth() + " target=" + boss.getTarget());
			helper.assertTrue(fireballs[0] > 0, "no explosive fireballs");
		}).thenSucceed();
	}
}
