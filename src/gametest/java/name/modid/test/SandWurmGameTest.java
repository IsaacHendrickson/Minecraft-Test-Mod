package name.modid.test;

import java.util.UUID;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;

import net.minecraft.core.BlockPos;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacements;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import name.modid.entity.ModEntities;
import name.modid.entity.SandWurm;
import name.modid.item.ModItems;

public class SandWurmGameTest {
	private static void floor(GameTestHelper helper, Block top) {
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				helper.setBlock(x, 0, z, Blocks.STONE);
				helper.setBlock(x, 1, z, top);
			}
		}
	}

	// The built-in mock player is always creative, so make a real survival one.
	private static ServerPlayer player(GameTestHelper helper, double x, double z) {
		ServerLevel level = helper.getLevel();
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(
				new GameProfile(UUID.randomUUID(), "bait" + level.getRandom().nextInt(100000)), false);
		ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		Vec3 at = helper.absoluteVec(new Vec3(x, 2, z));
		player.snapTo(at.x, at.y, at.z);
		// Tick the connection so the "still loading" protection runs out.
		helper.onEachTick(() -> player.connection.tick());
		return player;
	}

	private static void step(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().gameEvent(player, GameEvent.STEP, player.position());
	}

	@GameTest(maxTicks = 400)
	public void hearsLeapsBitesAndDigsBack(GameTestHelper helper) {
		floor(helper, Blocks.SAND);
		SandWurm wurm = helper.spawn(ModEntities.SAND_WURM, new BlockPos(1, 2, 1));
		wurm.setPersistenceRequired();
		ServerPlayer player = player(helper, 6.5, 6.5);
		Vec3 start = wurm.position();
		float[] before = new float[1];

		helper.startSequence()
				.thenIdle(80) // new players cannot be hurt straight away
				.thenExecute(() -> {
					helper.assertTrue(wurm.isBuried(), "should start buried, was " + wurm.getState());
					helper.assertTrue(wurm.isInvisible(), "should be hidden");
					helper.assertTrue(wurm.position().distanceTo(start) < 0.1, "should sit still with no vibrations");
					wurm.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(player), 5);
					helper.assertTrue(wurm.getHealth() == 40, "buried wurm should take no damage");
					before[0] = player.getHealth();
					step(helper, player);
				})
				.thenWaitUntil(() -> helper.assertTrue(wurm.getState() == SandWurm.State.LEAPING, "waiting for leap"))
				.thenExecute(() -> System.out.println("WURM travelled " + wurm.position().distanceTo(start) + " before leaping"))
				.thenWaitUntil(() -> helper.assertTrue(player.getHealth() < before[0], "waiting for bite"))
				.thenExecute(() -> System.out.println("WURM bite damage " + (before[0] - player.getHealth())))
				.thenWaitUntil(() -> helper.assertTrue(wurm.getState() == SandWurm.State.SURFACED, "waiting to land"))
				.thenExecute(() -> {
					double miss = wurm.position().subtract(player.position()).horizontalDistance();
					System.out.println("WURM landed " + miss + " from the player");
					helper.assertTrue(miss < 2.5, "landed too far away: " + miss);
					wurm.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(player), 5);
					helper.assertTrue(wurm.getHealth() == 35, "surfaced wurm should take damage, health " + wurm.getHealth());
				})
				.thenWaitUntil(() -> helper.assertTrue(wurm.getState() == SandWurm.State.DIGGING, "waiting to start digging"))
				.thenExecute(() -> System.out.println("WURM started digging"))
				.thenWaitUntil(() -> helper.assertTrue(wurm.isBuried(), "waiting to dig back in"))
				.thenExecute(() -> System.out.println("WURM buried again"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 300)
	public void sneakingIsNotHeard(GameTestHelper helper) {
		floor(helper, Blocks.SAND);
		SandWurm wurm = helper.spawn(ModEntities.SAND_WURM, new BlockPos(1, 2, 1));
		wurm.setPersistenceRequired();
		ServerPlayer player = player(helper, 6.5, 6.5);
		player.setShiftKeyDown(true);
		Vec3 start = wurm.position();

		helper.startSequence()
				.thenIdle(10)
				.thenExecute(() -> step(helper, player))
				.thenIdle(60)
				.thenExecute(() -> {
					helper.assertTrue(wurm.isBuried(), "should stay buried");
					helper.assertTrue(wurm.position().distanceTo(start) < 0.1, "should not move");
					player.setShiftKeyDown(false);
					step(helper, player);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					helper.assertTrue(wurm.position().distanceTo(start) > 0.5 || !wurm.isBuried(), "should hear a normal step");
					System.out.println("WURM heard the step once sneaking stopped");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 200)
	public void dropsScalesAndSurfacesOnStone(GameTestHelper helper) {
		floor(helper, Blocks.STONE);
		SandWurm wurm = helper.spawn(ModEntities.SAND_WURM, new BlockPos(3, 2, 3));
		wurm.setPersistenceRequired();
		ServerLevel level = helper.getLevel();

		helper.startSequence()
				.thenIdle(10)
				.thenIdle(90)
				.thenExecute(() -> {
					helper.assertTrue(wurm.getState() == SandWurm.State.SURFACED, "should stay on stone without digging");
					wurm.hurtServer(level, level.damageSources().generic(), 1000);
				})
				.thenIdle(30)
				.thenExecute(() -> {
					int scales = level.getEntitiesOfClass(ItemEntity.class, wurm.getBoundingBox().inflate(4)).stream()
							.filter(item -> item.getItem().is(ModItems.WURM_SCALE))
							.mapToInt(item -> item.getItem().getCount()).sum();
					System.out.println("WURM dropped scales " + scales);
					helper.assertTrue(scales >= 2 && scales <= 4, "expected 2-4 scales, got " + scales);
				})
				.thenSucceed();
	}

	@GameTest
	public void spawnRulesAndDesert(GameTestHelper helper) {
		floor(helper, Blocks.SAND);
		ServerLevel level = helper.getLevel();
		BlockPos onSand = helper.absolutePos(new BlockPos(4, 2, 4));
		BlockPos faraway = onSand.offset(400, 20, 400);
		level.setBlockAndUpdate(faraway.below(2), Blocks.STONE.defaultBlockState());
		level.setBlockAndUpdate(faraway.below(), Blocks.SAND.defaultBlockState());
		int allowed = 0;

		for (int i = 0; i < 8000; i++) {
			if (SpawnPlacements.checkSpawnRules(ModEntities.SAND_WURM, level, EntitySpawnReason.NATURAL, faraway, level.getRandom())) {
				allowed++;
			}
		}

		System.out.println("WURM spawn rolls allowed " + allowed + " of 8000");
		helper.assertTrue(allowed > 40 && allowed < 200, "should spawn on open sand, rarely: " + allowed);
		helper.setBlock(4, 1, 4, Blocks.STONE);
		helper.assertTrue(!SpawnPlacements.checkSpawnRules(
				ModEntities.SAND_WURM, level, EntitySpawnReason.NATURAL, onSand, level.getRandom()), "no spawning on stone");

		var desert = level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.DESERT).value();
		var monsters = desert.getAttributes()
				.applyModifier(EnvironmentAttributes.NATURAL_MOB_SPAWNS, EnvironmentAttributes.NATURAL_MOB_SPAWNS.defaultValue())
				.getMobsToSpawn(MobCategory.MONSTER);
		System.out.println("WURM desert monsters " + monsters.unwrap());
		helper.assertTrue(monsters.unwrap().toString().contains("sand_wurm"), "desert should list the sand wurm");
		helper.succeed();
	}
}
