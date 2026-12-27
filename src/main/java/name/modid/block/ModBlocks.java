package name.modid.block;

import java.util.function.Function;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;

import name.modid.TestMod;
import name.modid.wand.WandTableBlock;

/**
 * The mod's blocks: the wand table, and the blocks used by the spawner dungeons.
 *
 * <p>Reinforced stone is what the dungeon walls, floors and ceilings are made of. It takes a very long
 * time to mine (see {@link #REINFORCED_HARDNESS}) and needs a diamond pickaxe, so digging around the
 * rooms and puzzles is slow on purpose.
 */
public final class ModBlocks {
	// ----- Numbers you can tweak -----
	/**
	 * How hard reinforced stone is. Obsidian is 50. At 100, a diamond pickaxe takes about 19 seconds per
	 * block, and a netherite pickaxe with Efficiency V about 4 seconds.
	 */
	public static final float REINFORCED_HARDNESS = 100.0f;
	/** Blast resistance. Same as obsidian, so creepers and TNT can't blow a way in. */
	public static final float REINFORCED_BLAST_RESISTANCE = 1200.0f;

	public static final Block REINFORCED_STONE_BRICKS = register("reinforced_stone_bricks", Block::new, reinforced());
	public static final Block MOSSY_REINFORCED_STONE_BRICKS = register("mossy_reinforced_stone_bricks", Block::new, reinforced());
	public static final Block CHISELED_REINFORCED_STONE = register("chiseled_reinforced_stone", Block::new, reinforced());

	/** Seals a puzzle vault shut. Can't be broken; it vanishes when the room's puzzle is solved. */
	public static final Block VAULT_SEAL = register("vault_seal", Block::new, unbreakable());
	/** Hidden under each rune dial. Holds the glyph that dial must be turned to. */
	public static final Block RUNE_KEY = register("rune_key", RuneTabletBlock::new, unbreakable());

	/** Lights-out floor tile: using it flips it and the tiles next to it. Light them all to open the vault. */
	public static final Block RUNE_TILE = register("rune_tile", RuneTileBlock::new, puzzle()
			.lightLevel(state -> state.getValue(BlockStateProperties.LIT) ? 7 : 0));
	/** Combination dial: using it turns it to the next glyph. */
	public static final Block RUNE_DIAL = register("rune_dial", RuneDialBlock::new, puzzle().lightLevel(state -> 3));
	/** The hint for a row of rune dials, hung on a wall somewhere else in the dungeon. */
	public static final Block RUNE_TABLET = register("rune_tablet", RuneTabletBlock::new, puzzle().lightLevel(state -> 3));

	/** A pressure trap that looks almost like the floor around it. */
	public static final Block TRAP_FLOOR = register("trap_floor", TrapFloorBlock::new, puzzle());

	/** Crafts wands. See name.modid.wand. */
	public static final Block WAND_TABLE = register("wand_table", WandTableBlock::new, BlockBehaviour.Properties.of()
			.strength(2.5f)
			.sound(BlockSoundSets.WOOD));

	private ModBlocks() {
	}

	private static BlockBehaviour.Properties reinforced() {
		return BlockBehaviour.Properties.of()
				.strength(REINFORCED_HARDNESS, REINFORCED_BLAST_RESISTANCE)
				.requiresCorrectToolForDrops();
	}

	private static BlockBehaviour.Properties puzzle() {
		return BlockBehaviour.Properties.of()
				.strength(REINFORCED_HARDNESS, REINFORCED_BLAST_RESISTANCE)
				.requiresCorrectToolForDrops()
				.noLootTable();
	}

	private static BlockBehaviour.Properties unbreakable() {
		return BlockBehaviour.Properties.of()
				.strength(-1.0f, 3600000.0f)
				.noLootTable();
	}

	private static Block register(String name, Function<BlockBehaviour.Properties, Block> factory, BlockBehaviour.Properties properties) {
		ResourceKey<Block> blockKey = ResourceKey.create(Registries.BLOCK, TestMod.id(name));
		Block block = Registry.register(BuiltInRegistries.BLOCK, blockKey, factory.apply(properties.setId(blockKey)));
		ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, TestMod.id(name));
		Registry.register(BuiltInRegistries.ITEM, itemKey,
				new BlockItem(block, new Item.Properties().useBlockDescriptionPrefix().setId(itemKey)));
		return block;
	}

	public static void initialize() {
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.BUILDING_BLOCKS).register(tab -> {
			tab.accept(REINFORCED_STONE_BRICKS);
			tab.accept(MOSSY_REINFORCED_STONE_BRICKS);
			tab.accept(CHISELED_REINFORCED_STONE);
		});
		CreativeModeTabEvents.modifyOutputEvent(CreativeModeTabs.FUNCTIONAL_BLOCKS).register(tab -> {
			tab.accept(WAND_TABLE);
			tab.accept(VAULT_SEAL);
			tab.accept(RUNE_KEY);
			tab.accept(RUNE_TILE);
			tab.accept(RUNE_DIAL);
			tab.accept(RUNE_TABLET);
			tab.accept(TRAP_FLOOR);
		});
	}
}
