package name.modid.test;

import net.minecraft.client.CameraType;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import name.modid.effect.Burrowing;
import name.modid.entity.SandWurm;

/** Sneaks around as a real client, then draws the wurm crawling. */
public class SandWurmClientGameTest implements FabricClientGameTest {
	private static String where(ClientGameTestContext context, String label) {
		String text = context.computeOnClient(mc -> String.format("z=%.2f y=%.2f under=%s height=%.2f eyes=%.2f",
				mc.player.getZ(), mc.player.getY(), Burrowing.isBurrowed(mc.player), mc.player.getBbHeight(), mc.player.getEyeHeight()));
		System.out.println("WURM client " + label + " " + text);
		return text;
	}

	private static double z(ClientGameTestContext context) {
		return context.computeOnClient(mc -> mc.player.getZ());
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getConnection().waitForChunksRender();
			var server = game.getServer();
			server.runCommand("difficulty normal");
			server.runCommand("time set day");
			server.runCommand("fill -12 99 -20 20 99 30 minecraft:stone");
			server.runCommand("fill -12 100 -20 20 100 30 minecraft:sand");
			server.runCommand("fill -12 101 -20 20 106 30 minecraft:air");
			server.runCommand("tp @a 0.5 101 -15.5 0 0");
			server.runCommand("gamemode survival @a");
			context.waitTicks(80);

			context.getInput().holdKey(options -> options.keyShift);
			context.getInput().holdKey(options -> options.keyUp);
			context.waitTicks(10);
			double from = z(context);
			context.waitTicks(40);
			System.out.println("WURM client normal sneak moved " + (z(context) - from));
			context.getInput().releaseKey(options -> options.keyUp);
			context.getInput().releaseKey(options -> options.keyShift);

			server.runCommand("effect give @a test-mod:burrowing 600");
			server.runCommand("tp @a 0.5 101 -15.5 0 0");
			context.waitTicks(10);
			where(context, "with potion, standing");
			context.getInput().holdKey(options -> options.keyShift);
			context.waitTicks(10);
			where(context, "sneaking");
			context.takeScreenshot("burrow-first-person");
			server.runCommand("fill -3 101 -2 3 101 3 minecraft:sand");
			context.getInput().holdKey(options -> options.keyUp);
			context.waitTicks(10);
			from = z(context);
			context.waitTicks(40);
			System.out.println("WURM client burrowed sneak moved " + (z(context) - from));
			for (int i = 0; i < 14; i++) {
				context.waitTicks(5);
				where(context, "walking over the step");
			}
			context.getInput().releaseKey(options -> options.keyUp);
			context.runOnClient(mc -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
			context.waitTicks(10);
			context.takeScreenshot("burrow-third-person");
			server.runCommand("execute as @a at @s run fill ~-2 100 ~-2 ~2 100 ~2 minecraft:stone");
			context.waitTicks(10);
			where(context, "on stone");
			context.getInput().releaseKey(options -> options.keyShift);
			context.runOnClient(mc -> mc.options.setCameraType(CameraType.FIRST_PERSON));

			server.runCommand("gamemode creative @a");
			server.runCommand("fill 8 100 -4 16 100 6 minecraft:stone");
			server.runCommand("tp @a 4.5 103 1.5 -90 30");
			context.waitTicks(10);
			server.runCommand("summon test-mod:sand_wurm 12.5 101 1.5 {PersistenceRequired:1b}");
			for (int i = 0; i < 60; i++) {
				context.waitTicks(3);
				context.takeScreenshot("crawl-" + i);
				server.runOnServer(s -> {
					var p = s.getPlayerList().getPlayers().get(0);
					for (SandWurm w : p.level().getEntitiesOfClass(SandWurm.class, p.getBoundingBox().inflate(30))) {
						System.out.println("WURM client wurm " + w.getState() + " at " + w.position());
					}
				});
			}
		}
	}
}
