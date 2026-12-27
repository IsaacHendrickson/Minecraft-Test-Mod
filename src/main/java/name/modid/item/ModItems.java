package name.modid.item;

import java.util.Map;
import java.util.function.Function;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SpawnEggItem;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;

import name.modid.TestMod;
import name.modid.entity.ModEntities;
import name.modid.wand.WandCrafting;
import name.modid.wand.WandEffects;
import name.modid.wand.WandItem;
import name.modid.wand.WandPrimary;
import name.modid.wand.WandSecondary;

public final class ModItems {
	public static final Item TEST_ITEM = register("test_item", Item::new, new Item.Properties());
	public static final Item WURM_SCALE = register("wurm_scale", Item::new, new Item.Properties());
	public static final Item SAND_WURM_SPAWN_EGG = register("sand_wurm_spawn_egg", SpawnEggItem::new,
			new Item.Properties().spawns(ModEntities.SAND_WURM));
	public static final Item GIANT_BLAZE_SPAWN_EGG = register("giant_blaze_spawn_egg", SpawnEggItem::new,
			new Item.Properties().spawns(ModEntities.GIANT_BLAZE));
	/** Made at the wand table. What it does is stored on each wand; see name.modid.wand. */
	public static final Item WAND = register("wand", WandItem::new, new Item.Properties().durability(100));
	/** Meat a sand wurm will stop to eat. The list is in data/test-mod/tags/item/wurm_bait.json. */
	public static final TagKey<Item> WURM_BAIT = TagKey.create(Registries.ITEM, TestMod.id("wurm_bait"));

	private ModItems() {
	}

	private static Item register(String name, Function<Item.Properties, Item> factory, Item.Properties properties) {
		ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, TestMod.id(name));
		Item item = factory.apply(properties.setId(key));
		return Registry.register(BuiltInRegistries.ITEM, key, item);
	}

	public static void initialize() {
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.INGREDIENTS)
				.register(tab -> {
					tab.accept(TEST_ITEM);
					tab.accept(WURM_SCALE);
				});
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.SPAWN_EGGS)
				.register(tab -> {
					tab.accept(SAND_WURM_SPAWN_EGG);
					tab.accept(GIANT_BLAZE_SPAWN_EGG);
				});
		// One sample wand of each kind.
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.COMBAT)
				.register(tab -> {
					for (WandPrimary primary : WandPrimary.values()) {
						tab.accept(WandCrafting.create(new WandEffects(primary,
								Map.of(WandSecondary.POWER, 1, WandSecondary.SWIFT, 1)), 300));
					}
				});
	}
}
