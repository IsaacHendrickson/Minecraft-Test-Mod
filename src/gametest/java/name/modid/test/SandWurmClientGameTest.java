package name.modid.test;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gameevent.GameEvent;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/** Draws the wurm in each of its states on a real client. */
public class SandWurmClientGameTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getConnection().waitForChunksRender();
			var server = game.getServer();
			server.runCommand("difficulty normal");
			server.runCommand("time set day");
			server.runCommand("fill -8 99 -8 8 99 8 minecraft:stone");
			server.runCommand("fill -8 100 -8 8 100 8 minecraft:sand");
			server.runCommand("tp @a 0 101 -5 0 20");
			context.waitTicks(80);
			server.runCommand("gamemode survival @a");
			server.runCommand("summon test-mod:sand_wurm 0 101 3 {PersistenceRequired:1b}");
			context.waitTicks(10);
			context.takeScreenshot("wurm-buried");
			server.runOnServer(s -> {
				ServerPlayer player = s.getPlayerList().getPlayers().get(0);
				player.level().gameEvent(player, GameEvent.STEP, player.position());
			});

			for (int i = 0; i < 16; i++) {
				context.waitTicks(5);
				context.takeScreenshot("wurm-attack-" + i);
			}

			float health = server.computeOnServer(s -> s.getPlayerList().getPlayers().get(0).getHealth());
			System.out.println("WURM client test player health " + health);

			if (health >= 20) {
				throw new AssertionError("wurm never bit the player");
			}

			server.runCommand("summon minecraft:item_display 2 102 -2 {item:{id:\"test-mod:wurm_scale\"}}");
			server.runCommand("give @a test-mod:sand_wurm_spawn_egg");
			context.waitTicks(20);
			context.takeScreenshot("wurm-items");
		}
	}
}
