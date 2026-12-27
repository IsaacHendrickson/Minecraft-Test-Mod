package name.modid;

import net.fabricmc.api.ModInitializer;

import net.minecraft.resources.Identifier;

import name.modid.block.ModBlocks;
import name.modid.effect.Burrowing;
import name.modid.entity.ModEntities;
import name.modid.item.ModItems;
import name.modid.wand.WandEffects;
import name.modid.wand.WandTableMenu;
import name.modid.world.ModFeatures;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TestMod implements ModInitializer {
	public static final String MOD_ID = "test-mod";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	// That way, it's clear which mod wrote info, warnings, and errors.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// This code runs as soon as Minecraft is in a mod-load-ready state.
		// However, some things (like resources) may still be uninitialized.
		// Proceed with mild caution.

		ModEntities.initialize();
		WandEffects.initialize();
		ModItems.initialize();
		ModBlocks.initialize();
		WandTableMenu.initialize();
		ModFeatures.initialize();
		Burrowing.initialize();

		LOGGER.info("Hello Fabric world!");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
