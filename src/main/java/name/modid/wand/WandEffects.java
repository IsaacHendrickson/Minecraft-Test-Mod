package name.modid.wand;

import java.util.Map;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.network.codec.ByteBufCodecs;

import name.modid.TestMod;

/** What a crafted wand does. Saved on the wand item. */
public record WandEffects(WandPrimary primary, Map<WandSecondary, Integer> secondaries) {
	/** The strongest a secondary effect can get. */
	public static final int MAX_LEVEL = 3;

	public static final Codec<WandEffects> CODEC = RecordCodecBuilder.create(builder -> builder.group(
			WandPrimary.CODEC.fieldOf("primary").forGetter(WandEffects::primary),
			Codec.unboundedMap(WandSecondary.CODEC, Codec.intRange(1, MAX_LEVEL)).optionalFieldOf("secondaries", Map.of())
					.forGetter(WandEffects::secondaries)
	).apply(builder, WandEffects::new));

	public static final DataComponentType<WandEffects> TYPE = Registry.register(
			BuiltInRegistries.DATA_COMPONENT_TYPE,
			TestMod.id("wand_effects"),
			DataComponentType.<WandEffects>builder().persistent(CODEC).networkSynchronized(ByteBufCodecs.fromCodec(CODEC, () -> NbtAccounter.create(65536L))).build());

	public WandEffects {
		secondaries = Map.copyOf(secondaries);
	}

	/** The level of a secondary effect, or 0 if the wand doesn't have it. */
	public int level(WandSecondary secondary) {
		return this.secondaries.getOrDefault(secondary, 0);
	}

	public static void initialize() {
		// Calling this loads the class, which registers the component above.
	}
}
