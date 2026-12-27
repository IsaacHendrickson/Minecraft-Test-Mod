package name.modid.wand;

import java.util.function.Consumer;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;

/** A wand made at the wand table. Use it to cast the spell stored in its {@link WandEffects}. */
public class WandItem extends Item {
	/** How much shorter each level of Swift makes the wait between casts. */
	private static final float SWIFT_PER_LEVEL = 0.2f;

	public WandItem(Properties properties) {
		super(properties);
	}

	@Override
	public InteractionResult use(Level level, Player player, InteractionHand hand) {
		ItemStack wand = player.getItemInHand(hand);
		WandEffects effects = wand.get(WandEffects.TYPE);
		if (effects == null) {
			return InteractionResult.PASS;
		}
		if (level instanceof ServerLevel serverLevel) {
			WandCaster.cast(serverLevel, player, effects);
			float wait = 1.0f - SWIFT_PER_LEVEL * effects.level(WandSecondary.SWIFT);
			// All wands share one wait, so carrying several doesn't get around it.
			player.getCooldowns().addCooldown(wand, Math.round(effects.primary().cooldownTicks * wait));
			wand.hurtAndBreak(1, player, hand);
		}
		return InteractionResult.SUCCESS;
	}

	@Override
	public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> lines, TooltipFlag flag) {
		WandEffects effects = stack.get(WandEffects.TYPE);
		if (effects == null) {
			lines.accept(Component.translatable("item.test-mod.wand.empty").withStyle(ChatFormatting.GRAY));
			return;
		}
		lines.accept(effects.primary().description().copy().withStyle(ChatFormatting.GOLD));
		for (WandSecondary secondary : WandSecondary.values()) {
			int level = effects.level(secondary);
			if (level > 0) {
				lines.accept(Component.translatable("item.test-mod.wand.secondary", secondary.displayName(),
						Component.translatable("enchantment.level." + level), secondary.description()).withStyle(ChatFormatting.AQUA));
			}
		}
	}
}
