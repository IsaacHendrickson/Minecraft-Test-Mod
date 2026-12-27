package name.modid.test;

import java.util.Map;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import name.modid.block.ModBlocks;
import name.modid.item.ModItems;
import name.modid.wand.*;

public class WandGameTest {
	@GameTest
	public void crafting(GameTestHelper helper) {
		Player player = helper.makeMockPlayer(GameType.SURVIVAL);
		BlockPos table = new BlockPos(1, 2, 1);
		helper.setBlock(table, ModBlocks.WAND_TABLE);
		BlockPos abs = helper.absolutePos(table);
		player.snapTo(abs.getX() + 0.5, abs.getY() + 1, abs.getZ() + 0.5, 0, 0);
		WandTableMenu menu = new WandTableMenu(1, player.getInventory(), ContainerLevelAccess.create(helper.getLevel(), abs));
		helper.assertTrue(menu.stillValid(player), "menu not valid");
		Item[] give = {Items.BLAZE_ROD, Items.BLAZE_POWDER, Items.QUARTZ, Items.STRING, Items.DIRT};
		for (int i = 0; i < give.length; i++) {
			player.getInventory().setItem(9 + i, new ItemStack(give[i], 3));
		}
		for (int i = 0; i < give.length; i++) {
			System.out.println("WT missing=" + menu.missing().map(c -> c.getString()).orElse("none"));
			menu.quickMoveStack(player, WandTableMenu.RESULT + 1 + i);
		}
		helper.assertTrue(menu.slots.get(WandTableMenu.RESULT + 5).getItem().is(Items.DIRT), "dirt went into the table");
		ItemStack out = menu.slots.get(WandTableMenu.RESULT).getItem();
		System.out.println("WT result=" + out + " name=" + out.getHoverName().getString() + " max=" + out.getMaxDamage() + " fx=" + out.get(WandEffects.TYPE));
		helper.assertTrue(out.is(ModItems.WAND) && out.getMaxDamage() == 300, "no wand");
		int crafted = 0;
		while (!menu.quickMoveStack(player, WandTableMenu.RESULT).isEmpty()) {
			crafted++;
		}
		System.out.println("WT crafted=" + crafted + " in inventory=" + player.getInventory().countItem(ModItems.WAND));
		helper.assertTrue(crafted == 3 && player.getInventory().countItem(ModItems.WAND) == 3, "crafted " + crafted);
		for (int i = 0; i < WandTableMenu.INPUTS; i++) {
			helper.assertTrue(menu.slots.get(i).getItem().isEmpty(), "leftover in " + i);
		}
		// Closing gives ingredients back.
		menu.slots.get(WandTableMenu.ROD).set(new ItemStack(Items.STICK, 5));
		menu.removed(player);
		helper.assertTrue(player.getInventory().countItem(Items.STICK) == 5, "stick lost");
		// Saving and loading.
		var ops = helper.getLevel().registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
		var tag = ItemStack.CODEC.encodeStart(ops, out.isEmpty() ? player.getInventory().getItem(8) : out).getOrThrow();
		System.out.println("WT saved=" + tag + " same=" + ItemStack.CODEC.parse(ops, tag).getOrThrow().get(WandEffects.TYPE));
		var recipe = helper.getLevel().getServer().getRecipeManager().getRecipes().stream()
				.filter(r -> r.id().identifier().toString().equals("test-mod:wand_table")).findFirst();
		helper.assertTrue(recipe.isPresent(), "wand table recipe didn't load");
		helper.succeed();
	}

	private static Zombie zombie(ServerLevel level, Vec3 at) {
		Zombie zombie = EntityTypes.ZOMBIE.create(level, EntitySpawnReason.MOB_SUMMONED);
		zombie.snapTo(at.x, at.y, at.z, 0, 0);
		zombie.setNoAi(true);
		level.addFreshEntity(zombie);
		return zombie;
	}

	@GameTest(maxTicks = 100)
	public void casting(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos base = helper.absolutePos(new BlockPos(0, 0, 0)).above(80);
		int n = 0;
		for (WandPrimary primary : WandPrimary.values()) {
			BlockPos floor = base.above(12 * n++);
			for (BlockPos pos : BlockPos.betweenClosed(floor.offset(-3, 0, -3), floor.offset(3, 0, 22))) {
				level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
			}
			Vec3 feet = Vec3.atBottomCenterOf(floor.above());
			Player player = helper.makeMockPlayer(GameType.SURVIVAL);
			// Look along +z, slightly down so blink lands near the zombie.
			player.snapTo(feet.x, feet.y, feet.z, 0, primary == WandPrimary.BLINK ? 14 : 5);
			player.setHealth(8);
			double far = primary == WandPrimary.HEALING ? 3 : 6;
			Zombie first = zombie(level, feet.add(primary == WandPrimary.BLINK ? 1.5 : 0, 0, far));
			Zombie second = zombie(level, feet.add(-1, 0, far + 4.5));
			ItemStack wand = WandCrafting.create(new WandEffects(primary, Map.of(WandSecondary.CHAIN, 1, WandSecondary.SNARE, 2,
					WandSecondary.LEECH, 1, WandSecondary.WARD, 1)), 100);
			player.setItemInHand(InteractionHand.MAIN_HAND, wand);
			var result = wand.use(level, player, InteractionHand.MAIN_HAND);
			boolean snared = first.hasEffect(MobEffects.SLOWNESS);
			boolean chained = second.hasEffect(MobEffects.SLOWNESS);
			System.out.println("WT " + primary + " result=" + result + " first=" + first.getHealth() + " fire=" + first.getRemainingFireTicks()
					+ " snared=" + snared + " motion=" + first.getDeltaMovement() + " second=" + second.getHealth() + " chained=" + chained
					+ " player hp=" + player.getHealth() + " moved=" + player.position().subtract(feet) + " ward=" + player.hasEffect(MobEffects.RESISTANCE)
					+ " cooldown=" + player.getCooldowns().isOnCooldown(wand) + " used=" + wand.getDamageValue());
			helper.assertTrue(snared, primary + " missed");
			helper.assertTrue(chained, primary + " didn't chain");
			helper.assertTrue(wand.getDamageValue() == 1 && player.getCooldowns().isOnCooldown(wand), primary + " no wear");
			helper.assertTrue(level.getBlockState(floor.offset(0, 0, 6)).is(Blocks.STONE), primary + " broke blocks");
		}
		helper.succeed();
	}
}
