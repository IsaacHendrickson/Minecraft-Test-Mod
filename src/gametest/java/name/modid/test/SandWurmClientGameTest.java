package name.modid.test;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gameevent.GameEvent;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;

import name.modid.entity.SandWurm;

/** Draws the wurm in each of its states on a real client. */
public class SandWurmClientGameTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		int[] hits = new int[1];
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
			if (entity instanceof ServerPlayer p) {
				hits[0]++;
				System.out.println("WURM hit tick " + p.level().getGameTime() + " type " + source.getMsgId()
						+ " by " + source.getEntity() + " amount " + taken + " health " + p.getHealth());
			}
		});
		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getConnection().waitForChunksRender();
			var server = game.getServer();
			server.runCommand("difficulty normal");
			server.runCommand("time set day");
			server.runCommand("fill -8 99 -8 8 99 8 minecraft:stone");
			server.runCommand("fill -8 100 -8 8 100 8 minecraft:sand");
			server.runCommand("tp @a 0 101 -5 0 20");
			context.waitTicks(80);
			server.runCommand("gamemode creative @a");
			server.runCommand("tp @a 0 103 -2 0 40");
			server.runCommand("summon test-mod:sand_wurm 0 101 3 {PersistenceRequired:1b}");
			server.runCommand("summon minecraft:item 2 101.2 3 {Item:{id:\"minecraft:beef\",count:1}}");

			for (int i = 0; i < 30; i++) {
				context.waitTicks(5);
				context.takeScreenshot("wurm-eat-" + i);
				server.runOnServer(s -> {
					ServerPlayer p = s.getPlayerList().getPlayers().get(0);
					for (SandWurm w : p.level().getEntitiesOfClass(SandWurm.class, p.getBoundingBox().inflate(30))) {
						System.out.println("WURM client eating " + w.getState() + " " + w.getStateTicks());
					}
				});
			}

			server.runCommand("kill @e[type=test-mod:sand_wurm]");
			server.runCommand("tp @a 0 101 -5 0 20");
			context.waitTicks(20);
			server.runCommand("gamemode survival @a");
			server.runCommand("summon test-mod:sand_wurm 0 101 3 {PersistenceRequired:1b}");
			context.waitTicks(10);
			context.takeScreenshot("wurm-buried");
			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().get(0);
				player.level().gameEvent(player, GameEvent.STEP, player.position());
			});

			for (int i = 0; i < 40; i++) {
				context.waitTicks(5);
				context.takeScreenshot("wurm-attack-" + i);
				server.runOnServer(s -> {
					ServerPlayer p = s.getPlayerList().getPlayers().get(0);
					for (SandWurm w : p.level().getEntitiesOfClass(SandWurm.class, p.getBoundingBox().inflate(30))) {
						System.out.println("WURM state tick " + p.level().getGameTime() + " " + w.getState() + " "
								+ w.getStateTicks() + " at " + w.position() + " player " + p.position() + " health " + p.getHealth());
					}
				});
			}

			float health = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).getHealth());
			System.out.println("WURM client test player health " + health);

			if (hits[0] < 2) {
				throw new AssertionError("expected repeat bites, got " + hits[0]);
			}

			server.runCommand("summon minecraft:item_display 2 102 -2 {item:{id:\"test-mod:wurm_scale\"}}");
			server.runCommand("give @a test-mod:sand_wurm_spawn_egg");
			context.waitTicks(20);
			context.takeScreenshot("wurm-items");
		}
	}
}
