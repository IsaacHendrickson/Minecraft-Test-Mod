package name.modid.wand;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;

import name.modid.item.ModItems;

/** The rules for turning a rod, a core and some charms into a wand. */
public final class WandCrafting {
	// ----- Numbers you can tweak -----
	/** What a wand's handle can be made of, and how many casts it lasts. */
	private static final Map<Item, Integer> RODS = Map.of(
			Items.STICK, 100,
			Items.BLAZE_ROD, 300,
			Items.BREEZE_ROD, 600);
	/** How many charm slots the table has. */
	public static final int CHARM_SLOTS = 4;
	/** How many different charms a wand needs at least. */
	public static final int MIN_DIFFERENT_CHARMS = 2;

	private WandCrafting() {
	}

	public static boolean isRod(ItemStack stack) {
		return RODS.containsKey(stack.getItem());
	}

	public static int uses(ItemStack rod) {
		return RODS.getOrDefault(rod.getItem(), 0);
	}

	/** What is still missing, to show in the wand table, or empty if the wand can be made. */
	public static Optional<Component> missing(ItemStack rod, ItemStack core, List<ItemStack> charms) {
		if (!isRod(rod)) {
			return Optional.of(Component.translatable("container.test-mod.wand_table.need_rod"));
		}
		if (WandPrimary.of(core) == null) {
			return Optional.of(Component.translatable("container.test-mod.wand_table.need_core"));
		}
		if (levels(charms).size() < MIN_DIFFERENT_CHARMS) {
			return Optional.of(Component.translatable("container.test-mod.wand_table.need_charms", MIN_DIFFERENT_CHARMS));
		}
		return Optional.empty();
	}

	/** The wand these items make, or an empty stack if something is missing. */
	public static ItemStack craft(ItemStack rod, ItemStack core, List<ItemStack> charms) {
		WandPrimary primary = WandPrimary.of(core);
		if (primary == null || missing(rod, core, charms).isPresent()) {
			return ItemStack.EMPTY;
		}
		return create(new WandEffects(primary, levels(charms)), uses(rod));
	}

	public static ItemStack create(WandEffects effects, int uses) {
		WandPrimary primary = effects.primary();
		ItemStack wand = new ItemStack(ModItems.WAND);
		wand.set(WandEffects.TYPE, effects);
		wand.set(DataComponents.MAX_DAMAGE, uses);
		wand.set(DataComponents.ITEM_NAME, Component.translatable("item.test-mod.wand.named", primary.displayName()));
		// Colours the gem. See assets/test-mod/items/wand.json.
		wand.set(DataComponents.CUSTOM_MODEL_DATA,
				new CustomModelData(List.of(), List.of(), List.of(), List.of(0xFF000000 | primary.color)));
		return wand;
	}

	/** One level for each slot holding the same charm, up to the maximum. */
	private static Map<WandSecondary, Integer> levels(List<ItemStack> charms) {
		Map<WandSecondary, Integer> levels = new EnumMap<>(WandSecondary.class);
		for (ItemStack charm : charms) {
			WandSecondary secondary = WandSecondary.of(charm);
			if (secondary != null) {
				levels.merge(secondary, 1, (a, b) -> Math.min(a + b, WandEffects.MAX_LEVEL));
			}
		}
		return levels;
	}
}
