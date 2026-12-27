package name.modid.wand;

import com.mojang.serialization.Codec;

import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.jspecify.annotations.Nullable;

/**
 * Extra effects on a wand, chosen by the items in the wand table's charm slots. Putting the same item
 * in more than one slot makes that effect stronger. What each one does is in {@link WandCaster}.
 */
public enum WandSecondary implements StringRepresentable {
	// Change the spell itself.
	POWER("power", Items.QUARTZ),
	SWIFT("swift", Items.REDSTONE),
	REACH("reach", Items.ARROW),
	BURST("burst", Items.GUNPOWDER),
	CHAIN("chain", Items.AMETHYST_SHARD),
	// Happen to whatever the spell hits.
	EMBER("ember", Items.MAGMA_CREAM),
	VENOM("venom", Items.SPIDER_EYE),
	SNARE("snare", Items.STRING),
	PUSH("push", Items.SLIME_BALL),
	REVEAL("reveal", Items.GLOWSTONE_DUST),
	// Happen to you.
	LEECH("leech", Items.GHAST_TEAR),
	HASTE("haste", Items.SUGAR),
	FEATHER("feather", Items.FEATHER),
	WARD("ward", Items.IRON_INGOT);

	public static final Codec<WandSecondary> CODEC = StringRepresentable.fromEnum(WandSecondary::values);

	private final String name;
	private final Item charm;

	WandSecondary(String name, Item charm) {
		this.name = name;
		this.charm = charm;
	}

	/** The effect this item gives as a charm, or null if it isn't a charm. */
	public static @Nullable WandSecondary of(ItemStack stack) {
		for (WandSecondary secondary : values()) {
			if (stack.is(secondary.charm)) {
				return secondary;
			}
		}
		return null;
	}

	public Item charm() {
		return this.charm;
	}

	public Component displayName() {
		return Component.translatable("wand.test-mod.secondary." + this.name);
	}

	public Component description() {
		return Component.translatable("wand.test-mod.secondary." + this.name + ".desc");
	}

	@Override
	public String getSerializedName() {
		return this.name;
	}
}
