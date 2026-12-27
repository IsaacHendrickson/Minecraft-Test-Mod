package name.modid.test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import name.modid.block.ModBlocks;
import name.modid.client.wand.WandTableScreen;
import name.modid.item.ModItems;
import name.modid.wand.WandTableMenu;

public class WandScreenTest implements FabricClientGameTest {
	private static void shot(ClientGameTestContext context, String name) {
		Path path = context.takeScreenshot(name);
		try {
			String data = Base64.getEncoder().encodeToString(Files.readAllBytes(path));
			for (int i = 0; i < data.length(); i += 6000) {
				System.out.println("SHOT " + name + " " + data.substring(i, Math.min(data.length(), i + 6000)));
			}
		} catch (java.io.IOException e) {
			throw new RuntimeException(e);
		}
	}

	@Override
	public void runTest(ClientGameTestContext context) {
		try (TestSingleplayerContext game = context.worldBuilder()
				.adjustSettings(creator -> creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE)).create()) {
			game.getServer().runCommand("gamemode survival @a");
			BlockPos pos = context.computeOnClient(c -> BlockPos.containing(c.player.position()).offset(2, 1, 0));
			game.getServer().runCommand("setblock %d %d %d test-mod:wand_table".formatted(pos.getX(), pos.getY(), pos.getZ()));
			context.waitFor(c -> c.level.getBlockState(pos).is(ModBlocks.WAND_TABLE));
			game.getConnection().waitForChunksRender();
			context.getInput().lookAt(pos);
			context.waitTicks(5);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitForScreen(WandTableScreen.class);
			context.waitTicks(5);
			shot(context, "empty");
			game.getServer().runOnServer(server -> {
				ServerPlayer player = game.getConnection().getServerPlayer();
				Item[] in = {Items.STICK, Items.ENDER_PEARL, Items.REDSTONE, Items.REDSTONE, Items.SUGAR, Items.SPIDER_EYE};
				for (int i = 0; i < in.length; i++) {
					player.containerMenu.slots.get(i).set(new ItemStack(in[i], 2));
				}
			});
			context.waitTicks(10);
			// The window is twice the size of the screen's own pixels: hover over the finished wand.
			context.getInput().setCursorPos((427 / 2 - 88 + 152) * 2, (240 / 2 - 83 + 39) * 2);
			context.waitTicks(5);
			shot(context, "result");
			context.getInput().setCursorPos((427 / 2 - 88 + 52) * 2, (240 / 2 - 83 + 39) * 2);
			context.waitTicks(5);
			shot(context, "core");
			game.getServer().runOnServer(server -> {
				ServerPlayer player = game.getConnection().getServerPlayer();
				player.containerMenu.quickMoveStack(player, WandTableMenu.RESULT);
			});
			context.setScreen(() -> null);
			context.waitTicks(10);
			game.getServer().runOnServer(server -> {
				ServerPlayer player = game.getConnection().getServerPlayer();
				player.closeContainer();
				System.out.println("WT after closing: sticks=" + player.getInventory().countItem(Items.STICK) + " pearls="
						+ player.getInventory().countItem(Items.ENDER_PEARL) + " redstone=" + player.getInventory().countItem(Items.REDSTONE)
						+ " wands=" + player.getInventory().countItem(ModItems.WAND));
				for (int i = 0; i < 36; i++) {
					if (player.getInventory().getItem(i).is(ModItems.WAND)) {
						player.setItemInHand(InteractionHand.MAIN_HAND, player.getInventory().getItem(i).copy());
					}
				}
			});
			context.waitTicks(20);
			shot(context, "held");
			System.out.println("WT before cast " + context.computeOnClient(c -> c.player.position()));
			context.getInput().lookAt(pos.offset(-8, 2, 0));
			context.waitTicks(2);
			context.getInput().pressKey(options -> options.keyUse);
			context.waitTicks(10);
			System.out.println("WT after cast " + context.computeOnClient(c -> c.player.position()));
			shot(context, "cast");
		}
	}
}
