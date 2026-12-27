package name.modid.client.wand;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import name.modid.TestMod;
import name.modid.wand.WandCrafting;
import name.modid.wand.WandPrimary;
import name.modid.wand.WandSecondary;
import name.modid.wand.WandTableMenu;

public class WandTableScreen extends AbstractContainerScreen<WandTableMenu> {
	private static final Identifier TEXTURE = TestMod.id("textures/gui/container/wand_table.png");
	private static final int TEXT_COLOR = 0xFF404040;

	public WandTableScreen(WandTableMenu menu, Inventory inventory, Component title) {
		super(menu, inventory, title);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		graphics.blit(GuiPipeline.TEXTURED, TEXTURE, this.leftPos, this.topPos, 0.0f, 0.0f, this.imageWidth, this.imageHeight, 256, 256);
		// Say what to add next until the wand is ready.
		this.menu.missing().ifPresent(text ->
				graphics.text(this.font, text, this.leftPos + 8, this.topPos + 61, TEXT_COLOR, false));
	}

	/** While the wand table is open, items that go in it say what they do. */
	public static void addIngredientTooltip(ItemStack stack, List<Component> lines) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.player == null || !(minecraft.player.containerMenu instanceof WandTableMenu)) {
			return;
		}
		if (WandCrafting.isRod(stack)) {
			lines.add(Component.translatable("container.test-mod.wand_table.rod", WandCrafting.uses(stack)).withStyle(ChatFormatting.GREEN));
		}
		WandPrimary primary = WandPrimary.of(stack);
		if (primary != null) {
			lines.add(Component.translatable("container.test-mod.wand_table.core", primary.displayName(), primary.description())
					.withStyle(ChatFormatting.GOLD));
		}
		WandSecondary secondary = WandSecondary.of(stack);
		if (secondary != null) {
			lines.add(Component.translatable("container.test-mod.wand_table.charm", secondary.displayName(), secondary.description())
					.withStyle(ChatFormatting.AQUA));
		}
	}
}
