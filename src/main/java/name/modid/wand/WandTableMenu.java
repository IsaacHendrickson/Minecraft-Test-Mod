package name.modid.wand;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import name.modid.TestMod;
import name.modid.block.ModBlocks;

/** The wand table's slots: a rod, a core and four charms, and the wand they make. */
public class WandTableMenu extends AbstractContainerMenu {
	public static final MenuType<WandTableMenu> TYPE = Registry.register(BuiltInRegistries.MENU,
			TestMod.id("wand_table"), new MenuType<>(WandTableMenu::new, FeatureFlagSet.of()));

	public static final int ROD = 0;
	public static final int CORE = 1;
	public static final int FIRST_CHARM = 2;
	public static final int INPUTS = FIRST_CHARM + WandCrafting.CHARM_SLOTS;
	public static final int RESULT = INPUTS;
	private static final int INVENTORY_START = RESULT + 1;
	private static final int INVENTORY_END = INVENTORY_START + Inventory.INVENTORY_SIZE;

	private final Container input = new SimpleContainer(INPUTS) {
		@Override
		public void setChanged() {
			super.setChanged();
			WandTableMenu.this.slotsChanged(this);
		}
	};
	private final ResultContainer output = new ResultContainer();
	private final ContainerLevelAccess access;

	public WandTableMenu(int containerId, Inventory inventory) {
		this(containerId, inventory, ContainerLevelAccess.NULL);
	}

	public WandTableMenu(int containerId, Inventory inventory, ContainerLevelAccess access) {
		super(TYPE, containerId);
		this.access = access;

		// These positions match assets/test-mod/textures/gui/container/wand_table.png.
		this.addInput(ROD, 20, 31, WandCrafting::isRod);
		this.addInput(CORE, 44, 31, stack -> WandPrimary.of(stack) != null);
		for (int i = 0; i < WandCrafting.CHARM_SLOTS; i++) {
			this.addInput(FIRST_CHARM + i, 72 + i % 2 * 18, 22 + i / 2 * 18, stack -> WandSecondary.of(stack) != null);
		}
		this.addSlot(new Slot(this.output, 0, 144, 31, Slot.Section.RESULT) {
			@Override
			public boolean mayPlace(ItemStack stack) {
				return false;
			}

			@Override
			public void onTake(Player player, ItemStack stack) {
				WandTableMenu.this.useIngredients();
				super.onTake(player, stack);
			}
		});
		this.addStandardInventorySlots(inventory, 8, 84);
	}

	private void addInput(int index, int x, int y, Predicate<ItemStack> allowed) {
		this.addSlot(new Slot(this.input, index, x, y, Slot.Section.INPUT) {
			@Override
			public boolean mayPlace(ItemStack stack) {
				return allowed.test(stack);
			}
		});
	}

	private List<ItemStack> charms() {
		return IntStream.range(FIRST_CHARM, INPUTS).mapToObj(this.input::getItem).toList();
	}

	/** What is still missing before a wand can be made. */
	public Optional<Component> missing() {
		return WandCrafting.missing(this.input.getItem(ROD), this.input.getItem(CORE), this.charms());
	}

	private void useIngredients() {
		for (int i = 0; i < INPUTS; i++) {
			this.input.removeItem(i, 1);
		}
	}

	@Override
	public void slotsChanged(Container container) {
		super.slotsChanged(container);
		if (container == this.input) {
			this.output.setItem(0, WandCrafting.craft(this.input.getItem(ROD), this.input.getItem(CORE), this.charms()));
		}
	}

	@Override
	public ItemStack quickMoveStack(Player player, int index) {
		Slot slot = this.slots.get(index);
		if (!slot.hasItem()) {
			return ItemStack.EMPTY;
		}
		ItemStack stack = slot.getItem();
		ItemStack before = stack.copy();

		if (index < INVENTORY_START) {
			if (!this.moveItemStackTo(stack, INVENTORY_START, INVENTORY_END, true)) {
				return ItemStack.EMPTY;
			}
		} else if (!this.moveItemStackTo(stack, ROD, INPUTS, false)) {
			return ItemStack.EMPTY;
		}

		if (stack.isEmpty()) {
			slot.setByPlayer(ItemStack.EMPTY);
		} else {
			slot.setChanged();
		}
		if (stack.getCount() == before.getCount()) {
			return ItemStack.EMPTY;
		}
		slot.onTake(player, stack);
		return before;
	}

	@Override
	public boolean canTakeItemForPickAll(ItemStack carried, Slot target) {
		return target.container != this.output && super.canTakeItemForPickAll(carried, target);
	}

	@Override
	public boolean stillValid(Player player) {
		return stillValid(this.access, player, ModBlocks.WAND_TABLE);
	}

	@Override
	public void removed(Player player) {
		super.removed(player);
		this.access.execute((level, pos) -> this.clearContainer(player, this.input));
	}

	public static void initialize() {
		// Calling this loads the class, which registers the menu type above.
	}
}
