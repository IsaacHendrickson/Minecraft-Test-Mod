package name.modid.wand;

import com.mojang.serialization.Codec;

import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.jspecify.annotations.Nullable;

import name.modid.item.ModItems;

/**
 * The main spell of a wand, chosen by the item in the wand table's core slot.
 * What each one does when cast is in {@link WandCaster}.
 *
 * <p>The numbers are: colour of the wand's gem, seconds between casts, damage (2 is one heart),
 * and how many blocks around the spot it lands it reaches (0 means only the creature you hit).
 */
public enum WandPrimary implements StringRepresentable {
	FIRE("fire", Items.BLAZE_POWDER, 0xFF7A1A, 1.0f, 6.0f, 0.0),
	FROST("frost", Items.SNOWBALL, 0x9BE8FF, 1.0f, 5.0f, 0.0),
	LIGHTNING("lightning", Items.COPPER_INGOT, 0xFFF06A, 2.5f, 9.0f, 1.5),
	BLINK("blink", Items.ENDER_PEARL, 0x2FBF9F, 3.0f, 3.0f, 3.0),
	GUST("gust", Items.WIND_CHARGE, 0xD5DDF5, 1.5f, 2.0f, 3.5),
	/** The damage number is how much it heals instead. */
	HEALING("healing", Items.GLISTERING_MELON_SLICE, 0xFF5C8A, 8.0f, 6.0f, 5.0),
	/** The explosion does the damage, so it has none of its own here. */
	BLAST("blast", Items.TNT, 0xE03A2A, 2.5f, 0.0f, 3.0),
	QUAKE("quake", ModItems.WURM_SCALE, 0xC9A45C, 2.0f, 6.0f, 1.5);

	public static final Codec<WandPrimary> CODEC = StringRepresentable.fromEnum(WandPrimary::values);

	private final String name;
	private final Item core;
	public final int color;
	public final int cooldownTicks;
	public final float damage;
	public final double radius;

	WandPrimary(String name, Item core, int color, float cooldownSeconds, float damage, double radius) {
		this.name = name;
		this.core = core;
		this.color = color;
		this.cooldownTicks = Math.round(cooldownSeconds * 20);
		this.damage = damage;
		this.radius = radius;
	}

	/** The spell this item gives as a core, or null if it isn't a core. */
	public static @Nullable WandPrimary of(ItemStack stack) {
		for (WandPrimary primary : values()) {
			if (stack.is(primary.core)) {
				return primary;
			}
		}
		return null;
	}

	public Item core() {
		return this.core;
	}

	public Component displayName() {
		return Component.translatable("wand.test-mod.primary." + this.name);
	}

	public Component description() {
		return Component.translatable("wand.test-mod.primary." + this.name + ".desc");
	}

	@Override
	public String getSerializedName() {
		return this.name;
	}
}
