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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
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

	private static ItemEntity drop(GameTestHelper helper, Item item, int count, double x, double y, double z) {
		Vec3 at = helper.absoluteVec(new Vec3(x, y, z));
		ItemEntity entity = new ItemEntity(helper.getLevel(), at.x, at.y, at.z, new ItemStack(item, count), 0, 0, 0);
		helper.getLevel().addFreshEntity(entity);
		return entity;
	}

	@GameTest(maxTicks = 900)
	public void meatComesBeforeAttacking(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 0);
		SandWurm wurm = wurm(helper, 2);
		ServerPlayer player = player(helper, 6.5, 2, 1.5);
		ItemEntity[] meat = new ItemEntity[1];
		long[] start = new long[1];

		helper.startSequence()
				.thenIdle(70)
				.thenExecute(() -> meat[0] = drop(helper, Items.BEEF, 2, 4.5, 2, 1.5))
				.thenWaitUntil(() -> helper.assertTrue(wurm.getState() == SandWurm.State.FEEDING, "start eating, " + wurm.getState()))
				.thenExecute(() -> {
					start[0] = helper.getLevel().getGameTime();
					System.out.println("WURM did start eating " + wurm.position().distanceTo(meat[0].position()) + " from the meat");
					step(helper, player); // right next to it
				})
				.thenWaitUntil(() -> helper.assertTrue(meat[0].getItem().getCount() == 1, "first piece"))
				.thenExecute(() -> {
					helper.assertTrue(player.getHealth() == 20 && wurm.getTarget() == player, "heard the player but kept eating");
					System.out.println("WURM did eat piece one after " + (helper.getLevel().getGameTime() - start[0]) + " ticks, state " + wurm.getState());
				})
				.thenWaitUntil(() -> helper.assertTrue(!meat[0].isAlive(), "second piece"))
				.thenExecute(() -> {
					helper.assertTrue(player.getHealth() == 20, "no bite while eating");
					System.out.println("WURM did eat piece two after " + (helper.getLevel().getGameTime() - start[0]) + " ticks");
				})
				.thenWaitUntil(() -> helper.assertTrue(player.getHealth() < 20, "back to hunting, " + wurm.getState()))
				.thenExecute(() -> System.out.println("WURM did attack again after " + (helper.getLevel().getGameTime() - start[0]) + " ticks"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 600)
	public void hitWhileEatingItDucks(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 40);
		SandWurm wurm = wurm(helper, 42);
		ServerPlayer player = player(helper, 9.5, 42, 9.5);
		ItemEntity[] meat = new ItemEntity[1];
		long[] hit = new long[1];

		helper.startSequence()
				.thenIdle(70)
				.thenExecute(() -> meat[0] = drop(helper, Items.MUTTON, 1, 4.5, 42, 1.5))
				.thenWaitUntil(() -> helper.assertTrue(wurm.getState() == SandWurm.State.FEEDING, "start eating"))
				.thenIdle(20)
				.thenExecute(() -> {
					helper.assertTrue(wurm.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(player), 6), "hittable");
					helper.assertTrue(wurm.getState() == SandWurm.State.SINKING, "ducks, " + wurm.getState());
					hit[0] = helper.getLevel().getGameTime();
				})
				.thenWaitUntil(() -> helper.assertTrue(wurm.isBuried(), "under"))
				.thenWaitUntil(() -> helper.assertTrue(wurm.getState() == SandWurm.State.FEEDING, "comes back"))
				.thenExecute(() -> {
					helper.assertTrue(meat[0].isAlive() && wurm.getHealth() == 34, "meat left, one hit taken");
					System.out.println("WURM hit while eating, back after " + (helper.getLevel().getGameTime() - hit[0]) + " ticks");
				})
				.thenWaitUntil(() -> helper.assertTrue(!meat[0].isAlive() && wurm.isBuried(), "finishes, " + wurm.getState()))
				.thenExecute(() -> System.out.println("WURM did finish the mutton"))
				.thenSucceed();
	}

	@GameTest(maxTicks = 300)
	public void onlyRawMeatOnSand(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 80);
		helper.setBlock(6, 81, 6, Blocks.STONE);
		SandWurm wurm = wurm(helper, 82);
		Vec3 start = wurm.position();

		helper.startSequence()
				.thenIdle(10)
				.thenExecute(() -> {
					drop(helper, Items.COOKED_BEEF, 1, 4.5, 82, 1.5);
					drop(helper, Items.ROTTEN_FLESH, 1, 1.5, 82, 4.5);
					drop(helper, Items.PORKCHOP, 1, 6.5, 82, 6.5);
				})
				.thenIdle(80)
				.thenExecute(() -> {
					helper.assertTrue(wurm.isBuried() && wurm.position().distanceTo(start) < 0.1, "nothing to eat, " + wurm.getState());
					System.out.println("WURM did ignore cooked beef, rotten flesh and meat on stone");
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 500)
	public void meatItCannotReachDoesNotTrapIt(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 120);

		for (int z = -4; z < 12; z++) {
			helper.setBlock(4, 121, z, Blocks.STONE);
		}

		SandWurm wurm = wurm(helper, 122);
		ServerPlayer player = player(helper, 1.5, 122, 6.5);
		ItemEntity meat = drop(helper, Items.CHICKEN, 1, 6.5, 122, 1.5);

		helper.startSequence()
				.thenIdle(90)
				.thenExecute(() -> step(helper, player))
				.thenWaitUntil(() -> helper.assertTrue(player.getHealth() < 20, "still hunts, " + wurm.getState()))
				.thenExecute(() -> {
					helper.assertTrue(meat.isAlive(), "never got there");
					System.out.println("WURM did attack despite out of reach meat");
				})
				.thenSucceed();
	}
}
