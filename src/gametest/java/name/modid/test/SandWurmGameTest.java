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
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.rabbit.Rabbit;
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
	private static void floor(GameTestHelper helper, Block top, int y) {
		for (int x = -4; x < 12; x++) {
			for (int z = -4; z < 12; z++) {
				helper.setBlock(x, y, z, Blocks.STONE);
				helper.setBlock(x, y + 1, z, top);
			}
		}
	}

	// The built-in mock player is always creative, so make a real survival one.
	private static ServerPlayer player(GameTestHelper helper, double x, double y, double z) {
		ServerLevel level = helper.getLevel();
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(
				new GameProfile(UUID.randomUUID(), "bait" + level.getRandom().nextInt(100000)), false);
		ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		Vec3 at = helper.absoluteVec(new Vec3(x, y, z));
		player.snapTo(at.x, at.y, at.z);
		// Tick the connection so the "still loading" protection runs out.
		helper.onEachTick(() -> player.connection.tick());
		return player;
	}

	private static void step(GameTestHelper helper, ServerPlayer player) {
		helper.getLevel().gameEvent(player, GameEvent.STEP, player.position());
	}

	private static SandWurm wurm(GameTestHelper helper, int y) {
		SandWurm wurm = helper.spawn(ModEntities.SAND_WURM, new BlockPos(1, y, 1));
		wurm.setPersistenceRequired();
		return wurm;
	}

	@GameTest(maxTicks = 800)
	public void keepsHuntingAPlayerWhoStopsMoving(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 0);
		SandWurm wurm = wurm(helper, 2);
		ServerPlayer player = player(helper, 6.5, 2, 6.5);
		int[] surfacedTicks = new int[1];
		long[] biteTick = new long[1];
		Vec3[] resting = new Vec3[1];
		helper.onEachTick(() -> {
			if (wurm.getState() == SandWurm.State.SURFACED) {
				surfacedTicks[0]++;
			}
		});

		helper.startSequence()
				.thenIdle(80)
				.thenExecute(() -> {
					helper.assertTrue(wurm.isBuried() && wurm.getTarget() == null, "should be waiting");
					step(helper, player); // the only noise the player ever makes
					player.setShiftKeyDown(true);
				})
				.thenWaitUntil(() -> helper.assertTrue(player.getHealth() < 20, "first bite"))
				.thenExecute(() -> {
					biteTick[0] = helper.getLevel().getGameTime();
					player.setHealth(20);
				})
				.thenWaitUntil(() -> helper.assertTrue(wurm.getState() == SandWurm.State.DIGGING, "dig after first bite"))
				.thenExecute(() -> System.out.println("WURM digging " + (helper.getLevel().getGameTime() - biteTick[0]) + " ticks after the bite"))
				.thenWaitUntil(() -> helper.assertTrue(player.getHealth() < 20, "second bite"))
				.thenExecute(() -> {
					System.out.println("WURM second bite " + (helper.getLevel().getGameTime() - biteTick[0]) + " ticks after the first");
					biteTick[0] = helper.getLevel().getGameTime();
					player.setHealth(20);
				})
				.thenWaitUntil(() -> helper.assertTrue(player.getHealth() < 20, "third bite"))
				.thenExecute(() -> {
					System.out.println("WURM third bite " + (helper.getLevel().getGameTime() - biteTick[0]) + " ticks after the second");
					helper.assertTrue(surfacedTicks[0] == 0, "waited on the surface for " + surfacedTicks[0]);
					player.snapTo(player.getX() + 40, player.getY(), player.getZ());
				})
				.thenIdle(60)
				.thenExecute(() -> {
					helper.assertTrue(wurm.getTarget() == null, "should have given up");
					helper.assertTrue(wurm.isBuried(), "should be hiding again, was " + wurm.getState());
					resting[0] = wurm.position();
				})
				.thenIdle(60)
				.thenExecute(() -> {
					helper.assertTrue(wurm.position().distanceTo(resting[0]) < 0.1, "should sit still after giving up");
					System.out.println("WURM gave up once the player was far away");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 300)
	public void sneakingIsNotHeard(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 40);
		SandWurm wurm = wurm(helper, 42);
		ServerPlayer player = player(helper, 6.5, 42, 6.5);
		player.setShiftKeyDown(true);
		Vec3 start = wurm.position();

		helper.startSequence()
				.thenIdle(10)
				.thenExecute(() -> step(helper, player))
				.thenIdle(60)
				.thenExecute(() -> {
					helper.assertTrue(wurm.getTarget() == null && wurm.position().distanceTo(start) < 0.1, "should not notice");
					System.out.println("WURM did not hear the sneaking player");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 1200)
	public void huntsAHoppingRabbit(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 80);
		SandWurm wurm = wurm(helper, 82);
		Rabbit rabbit = helper.spawn(EntityTypes.RABBIT, new BlockPos(7, 82, 7));
		int[] tick = new int[1];
		helper.onEachTick(() -> {
			if (tick[0]++ % 30 == 0 && rabbit.isAlive()) {
				Vec3 to = helper.absoluteVec(new Vec3((tick[0] / 30) % 2 == 0 ? 7 : 2, 82, (tick[0] / 90) % 2 == 0 ? 2 : 7));
				rabbit.getNavigation().moveTo(to.x, to.y, to.z, 1.0);
			}
		});

		helper.succeedWhen(() -> {
			helper.assertTrue(!rabbit.isAlive(), "waiting for the wurm to catch the rabbit");
			var cause = rabbit.getLastDamageSource();
			System.out.println("WURM rabbit killed by " + (cause == null ? null : cause.getEntity()));
			helper.assertTrue(cause != null && cause.getEntity() == wurm, "the wurm should be what killed it");
			System.out.println("WURM caught a rabbit after " + tick[0] + " ticks, target was " + wurm.getTarget());
		});
	}

	@GameTest(maxTicks = 300)
	public void hopsFromStoneBackToSand(GameTestHelper helper) {
		floor(helper, Blocks.STONE, 120);

		for (int x = 5; x < 9; x++) {
			for (int z = 0; z < 4; z++) {
				helper.setBlock(x, 121, z, Blocks.SAND);
			}
		}

		SandWurm wurm = wurm(helper, 122);
		helper.succeedWhen(() -> {
			helper.assertTrue(wurm.isBuried(), "waiting to reach the sand, " + wurm.getState());
			System.out.println("WURM hopped from stone to sand");
		});
	}

	@GameTest(maxTicks = 300)
	public void dropsScalesAndStaysUpWithNoSand(GameTestHelper helper) {
		floor(helper, Blocks.STONE, 160);
		SandWurm wurm = wurm(helper, 162);
		ServerLevel level = helper.getLevel();

		helper.startSequence()
				.thenIdle(60)
				.thenExecute(() -> {
					helper.assertTrue(wurm.getState() == SandWurm.State.SURFACED, "cannot dig into stone");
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
		floor(helper, Blocks.SAND, 200);
		ServerLevel level = helper.getLevel();
		BlockPos onSand = helper.absolutePos(new BlockPos(4, 202, 4));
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
		helper.setBlock(4, 201, 4, Blocks.STONE);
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
