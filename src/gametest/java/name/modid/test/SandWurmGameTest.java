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
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.core.component.DataComponents;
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
import name.modid.effect.Burrowing;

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

	private static String brewed(Container stand) {
		ItemStack stack = stand.getItem(0);
		PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
		return stack.getItem() + " " + (contents == null ? "-" : contents.potion().map(p -> p.getRegisteredName()).orElse("-"));
	}

	@GameTest(maxTicks = 1500)
	public void brewsFromWurmScales(GameTestHelper helper) {
		floor(helper, Blocks.STONE, 0);
		helper.setBlock(2, 2, 2, Blocks.BREWING_STAND);
		Container stand = (Container) helper.getLevel().getBlockEntity(helper.absolutePos(new BlockPos(2, 2, 2)));
		stand.setItem(0, PotionContents.createItemStack(Items.POTION, Potions.AWKWARD));
		stand.setItem(3, new ItemStack(ModItems.WURM_SCALE));
		stand.setItem(4, new ItemStack(Items.BLAZE_POWDER));

		helper.startSequence()
				.thenIdle(430)
				.thenExecute(() -> {
					System.out.println("WURM brewed " + brewed(stand));
					helper.assertTrue(brewed(stand).equals("minecraft:potion test-mod:burrowing"), brewed(stand));
					stand.setItem(3, new ItemStack(Items.REDSTONE));
				})
				.thenIdle(430)
				.thenExecute(() -> {
					System.out.println("WURM brewed " + brewed(stand));
					helper.assertTrue(brewed(stand).equals("minecraft:potion test-mod:long_burrowing"), brewed(stand));
					stand.setItem(3, new ItemStack(Items.GUNPOWDER));
				})
				.thenIdle(430)
				.thenExecute(() -> {
					System.out.println("WURM brewed " + brewed(stand));
					helper.assertTrue(brewed(stand).equals("minecraft:splash_potion test-mod:long_burrowing"), brewed(stand));
				})
				.thenSucceed();
	}

	private static void sneakOnGround(GameTestHelper helper, ServerPlayer player, boolean[] sneak) {
		helper.onEachTick(() -> {
			player.setShiftKeyDown(sneak[0]);
			player.setOnGround(true);
		});
	}

	private static void moveTo(GameTestHelper helper, ServerPlayer player, double x, double y, double z) {
		Vec3 at = helper.absoluteVec(new Vec3(x, y, z));
		player.snapTo(at.x, at.y, at.z);
	}

	private static String describe(ServerPlayer p) {
		return "under=" + Burrowing.isBurrowed(p) + " height=" + p.getBbHeight() + " eyes=" + p.getEyeHeight()
				+ " sneakSpeed=" + p.getAttributeValue(Attributes.SNEAKING_SPEED)
				+ " step=" + p.getAttributeValue(Attributes.STEP_HEIGHT) + " health=" + p.getHealth();
	}

	@GameTest(maxTicks = 900)
	public void goingUnder(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 40);
		for (int x = 8; x < 11; x++) {
			helper.setBlock(x, 41, 1, Blocks.STONE);
			helper.setBlock(x, 41, 8, Blocks.GRAVEL);
		}
		ServerPlayer player = player(helper, 3.5, 42, 3.5);
		boolean[] sneak = {false};
		sneakOnGround(helper, player, sneak);
		ServerLevel level = helper.getLevel();
		Monster[] husk = new Monster[1];

		helper.startSequence()
				.thenIdle(70)
				.thenExecute(() -> {
					sneak[0] = true;
				})
				.thenIdle(5)
				.thenExecute(() -> {
					helper.assertTrue(!Burrowing.isBurrowed(player), "no potion, no burrowing");
					player.addEffect(new MobEffectInstance(Burrowing.EFFECT, 2000));
				})
				.thenIdle(5)
				.thenExecute(() -> {
					System.out.println("WURM under " + describe(player));
					helper.assertTrue(Burrowing.isBurrowed(player) && player.getBbHeight() == 0.5f, "under");
					helper.assertTrue(!player.canBeSeenByAnyone(), "hidden");
					husk[0] = helper.spawn(EntityTypes.HUSK, new BlockPos(6, 42, 3));
					husk[0].setPersistenceRequired();
				})
				.thenIdle(100)
				.thenExecute(() -> {
					helper.assertTrue(husk[0].getTarget() != player && player.getHealth() == 20, "husk must not notice");
					helper.assertTrue(!player.hurtServer(level, level.damageSources().mobAttack(husk[0]), 5), "attack dodged");
					System.out.println("WURM husk ignored the burrowed player");
					sneak[0] = false;
				})
				.thenWaitUntil(() -> helper.assertTrue(player.getHealth() < 20, "husk attacks once you surface"))
				.thenExecute(() -> {
					System.out.println("WURM surfaced " + describe(player));
					helper.assertTrue(!Burrowing.isBurrowed(player) && player.getBbHeight() > 1.4f, "full size");
					husk[0].discard();
					player.setHealth(20);
					moveTo(helper, player, 9.5, 42, 1.5);
					sneak[0] = true;
				})
				.thenIdle(10)
				.thenExecute(() -> {
					helper.assertTrue(!Burrowing.isBurrowed(player), "not into stone");
					moveTo(helper, player, 9.5, 42, 8.5);
				})
				.thenIdle(5)
				.thenExecute(() -> {
					helper.assertTrue(Burrowing.isBurrowed(player), "gravel works, " + describe(player));
					husk[0] = helper.spawn(EntityTypes.HUSK, new BlockPos(3, 42, 8));
					husk[0].setNoAi(true);
					husk[0].hurtServer(level, level.damageSources().playerAttack(player), 1);
					helper.assertTrue(!Burrowing.isBurrowed(player), "attacking brings you up");
					System.out.println("WURM gravel ok, attack surfaced");
				})
				.thenIdle(20)
				.thenExecute(() -> helper.assertTrue(!Burrowing.isBurrowed(player), "cooldown"))
				.thenIdle(40)
				.thenExecute(() -> {
					helper.assertTrue(Burrowing.isBurrowed(player), "under again after cooldown");
					player.removeAllEffects();
				})
				.thenIdle(5)
				.thenExecute(() -> {
					helper.assertTrue(!Burrowing.isBurrowed(player)
							&& player.getAttributeValue(Attributes.SNEAKING_SPEED) < 0.4, "effect over, " + describe(player));
					System.out.println("WURM effect ended " + describe(player));
				})
				.thenSucceed();
	}

	@GameTest(maxTicks = 500)
	public void wurmLosesABurrowedPlayer(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 80);
		SandWurm wurm = wurm(helper, 82);
		ServerPlayer player = player(helper, 9.5, 82, 9.5);
		boolean[] sneak = {false};
		sneakOnGround(helper, player, sneak);

		helper.startSequence()
				.thenIdle(70)
				.thenExecute(() -> step(helper, player))
				.thenIdle(5)
				.thenExecute(() -> {
					helper.assertTrue(wurm.getTarget() == player, "heard");
					player.addEffect(new MobEffectInstance(Burrowing.EFFECT, 2000));
					sneak[0] = true;
				})
				.thenIdle(5)
				.thenExecute(() -> {
					helper.assertTrue(wurm.getTarget() == null, "lost");
					step(helper, player);
				})
				.thenIdle(100)
				.thenExecute(() -> {
					helper.assertTrue(wurm.getTarget() == null && player.getHealth() == 20, "still lost");
					System.out.println("WURM lost the burrowed player");
				})
				.thenSucceed();
	}

	private static void crawlTest(GameTestHelper helper, int y, String name) {
		SandWurm wurm = wurm(helper, y);
		boolean[] seen = new boolean[3]; // leapt, crawled, dove from a crawl
		Vec3[] start = new Vec3[1];
		int[] ticks = new int[1];
		helper.onEachTick(() -> {
			SandWurm.State state = wurm.getState();
			seen[0] |= state == SandWurm.State.LEAPING;
			if (state == SandWurm.State.SURFACED) {
				seen[1] = true;
				ticks[0]++;
				if (ticks[0] == 10) {
					start[0] = wurm.position();
				}
				if (ticks[0] == 50 && wurm.getState() == SandWurm.State.SURFACED) {
					System.out.println("WURM " + name + " crawls " + (wurm.position().distanceTo(start[0]) / 2) + " blocks a second");
				}
			}
			seen[2] |= state == SandWurm.State.DIGGING && wurm.isDivingFromCrawl();
		});
		helper.succeedWhen(() -> {
			helper.assertTrue(wurm.isBuried() && seen[1], "waiting to reach sand, " + wurm.getState() + " at "
					+ helper.relativeVec(wurm.position()));
			helper.assertTrue(!seen[0] && seen[2], "crawled rather than hopped, leapt=" + seen[0]);
			System.out.println("WURM " + name + " reached sand after " + ticks[0] + " ticks of crawling");
		});
	}

	@GameTest(maxTicks = 390)
	public void crawlsAcrossStoneToSand(GameTestHelper helper) {
		floor(helper, Blocks.STONE, 120);
		for (int x = 8; x < 11; x++) {
			for (int z = 0; z < 4; z++) {
				helper.setBlock(x, 121, z, Blocks.SAND);
			}
		}
		crawlTest(helper, 122, "straight");
	}

	@GameTest(maxTicks = 390)
	public void crawlsAroundAWall(GameTestHelper helper) {
		floor(helper, Blocks.STONE, 160);
		for (int x = 8; x < 11; x++) {
			for (int z = 0; z < 3; z++) {
				helper.setBlock(x, 161, z, Blocks.SAND);
			}
		}
		for (int z = -4; z < 6; z++) {
			helper.setBlock(5, 162, z, Blocks.STONE);
			helper.setBlock(5, 163, z, Blocks.STONE);
		}
		crawlTest(helper, 162, "around a wall");
	}

	@GameTest(maxTicks = 900)
	public void meatComesBeforeAttacking(GameTestHelper helper) {
		floor(helper, Blocks.SAND, 200);
		SandWurm wurm = wurm(helper, 202);
		ServerPlayer player = player(helper, 6.5, 202, 1.5);
		ItemEntity[] meat = new ItemEntity[1];
		long[] start = new long[1];

		helper.startSequence()
				.thenIdle(70)
				.thenExecute(() -> meat[0] = drop(helper, Items.BEEF, 2, 4.5, 202, 1.5))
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
}
