package name.modid.test;

import java.util.List;
import java.util.UUID;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.fabricmc.fabric.api.gametest.v1.GameTest;

import name.modid.block.ModBlocks;
import name.modid.block.RuneDialBlock;
import name.modid.block.RuneTileBlock;
import name.modid.block.TrapFloorBlock;
import name.modid.block.TrapType;
import name.modid.world.DungeonBuilder;
import name.modid.world.SpawnerDungeonFeature;

public class DungeonGameTest {
	private static ServerPlayer player(GameTestHelper helper, Vec3 at) {
		ServerLevel level = helper.getLevel();
		CommonListenerCookie cookie = CommonListenerCookie.createInitial(
				new GameProfile(UUID.randomUUID(), "victim" + level.getRandom().nextInt(100000)), false);
		ServerPlayer player = new ServerPlayer(level.getServer(), level, cookie.gameProfile(), cookie.clientInformation());
		Connection connection = new Connection(PacketFlow.SERVERBOUND);
		new EmbeddedChannel(connection);
		level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
		player.setGameMode(GameType.SURVIVAL);
		player.snapTo(at.x, at.y, at.z);
		helper.onEachTick(() -> player.connection.tick());
		return player;
	}

	private static String map(ServerLevel level, BlockPos corner, int dy) {
		StringBuilder out = new StringBuilder();
		for (int z = 0; z < DungeonBuilder.SIZE; z++) {
			StringBuilder line = new StringBuilder();
			for (int x = 0; x < DungeonBuilder.SIZE; x++) {
				BlockPos floor = corner.offset(x, 0, z);
				BlockState f = level.getBlockState(floor);
				BlockState s = level.getBlockState(floor.above(dy));
				char c;
				if (s.is(Blocks.SPAWNER)) c = 'S';
				else if (s.is(Blocks.CHEST)) c = 'C';
				else if (s.is(ModBlocks.VAULT_SEAL)) c = 'V';
				else if (s.is(ModBlocks.RUNE_DIAL)) c = 'D';
				else if (s.is(ModBlocks.RUNE_TABLET)) c = 'H';
				else if (s.is(Blocks.LAVA)) c = '~';
				else if (s.is(Blocks.BOOKSHELF)) c = 'B';
				else if (s.is(Blocks.COBWEB)) c = 'w';
				else if (f.is(ModBlocks.RUNE_TILE) && s.isAir()) c = f.getValue(RuneTileBlock.LIT) ? 'O' : 'o';
				else if (f.is(ModBlocks.TRAP_FLOOR) && s.isAir()) c = f.getValue(TrapFloorBlock.TRAP).name().charAt(0);
				else if (f.is(Blocks.LAVA)) c = '~';
				else if (s.isAir()) c = '.';
				else if (s.is(ModBlocks.REINFORCED_STONE_BRICKS) || s.is(ModBlocks.MOSSY_REINFORCED_STONE_BRICKS)) c = '#';
				else if (s.is(ModBlocks.CHISELED_REINFORCED_STONE)) c = 'I';
				else c = '+';
				line.append(c);
			}
			out.append(line).append('\n');
		}
		return out.toString();
	}

	@GameTest(maxTicks = 400)
	public void dungeonsGenerateAndPuzzlesOpen(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		int dials = 0;
		int runes = 0;
		int vaultItems = 0;
		for (int i = 0; i < 8; i++) {
			BlockPos corner = helper.absolutePos(new BlockPos(50 + i * 45, 20, 50));
			DungeonBuilder dungeon = DungeonBuilder.build(level, RandomSource.create(1000 + i), corner);
			System.out.println("DUNGEON " + i + " rooms=" + dungeon.rooms + " corridors=" + dungeon.corridors.size());
			if (i < 4) {
				System.out.println("DUNGEON MAP " + i + " (1 up)\n" + map(level, corner, 1));
				System.out.println("DUNGEON MAP " + i + " (2 up)\n" + map(level, corner, 2));
			}
			int reinforced = 0;
			int spawners = 0;
			int chests = 0;
			for (BlockPos pos : BlockPos.betweenClosed(corner.offset(0, -12, 0), corner.offset(DungeonBuilder.SIZE, 16, DungeonBuilder.SIZE))) {
				BlockState state = level.getBlockState(pos);
				if (state.is(ModBlocks.REINFORCED_STONE_BRICKS) || state.is(ModBlocks.MOSSY_REINFORCED_STONE_BRICKS)) reinforced++;
				if (state.is(Blocks.SPAWNER)) spawners++;
				if (state.is(Blocks.CHEST)) chests++;
			}
			System.out.println("DUNGEON " + i + " reinforced=" + reinforced + " spawners=" + spawners + " chests=" + chests + " seals=" + dungeon.seals.size());
			helper.assertTrue(reinforced > 1500, "few reinforced blocks: " + reinforced);
			helper.assertTrue(spawners >= 1, "no spawner");
			helper.assertTrue(chests >= 2, "few chests");

			// Vault chests must hold seals shut, then open when solved.
			for (BlockPos seal : dungeon.seals) {
				helper.assertTrue(level.getBlockState(seal).is(ModBlocks.VAULT_SEAL), "seal missing before solving at " + seal);
			}
			for (int d = 0; d < dungeon.dialSets.size(); d++) {
				List<BlockPos> row = dungeon.dialSets.get(d);
				List<BlockPos> tablets = dungeon.hintTablets.get(d);
				System.out.println("DUNGEON " + i + " dials=" + row + " tablets=" + tablets);
				helper.assertTrue(row.size() >= 3 && tablets.size() == row.size(), "dials/tablets " + row.size() + "/" + tablets.size());
				for (BlockPos dial : row) {
					// Each dial is set into a wall (open on at least one side) with its key under it,
					// and its tablet under the same marker shows the right glyph.
					helper.assertTrue(level.getBlockState(dial.below()).is(ModBlocks.RUNE_KEY), "no key under dial " + dial);
					boolean faces = false;
					for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
						if (level.getBlockState(dial.relative(side)).isAir()) faces = true;
					}
					helper.assertTrue(faces, "dial buried " + dial);
					net.minecraft.world.level.block.Block marker = level.getBlockState(dial.above()).getBlock();
					BlockPos tablet = tablets.stream().filter(t -> level.getBlockState(t.above()).is(marker)).findFirst().orElse(null);
					helper.assertTrue(tablet != null, "no tablet for marker " + marker);
					helper.assertTrue(level.getBlockState(tablet).getValue(RuneDialBlock.GLYPH) == RuneDialBlock.keyGlyph(level, dial), "tablet glyph wrong");
					for (BlockPos seal : dungeon.seals) {
						helper.assertTrue(dial.distManhattan(seal) > 2, "dial right by the seal " + dial);
					}
				}
				for (BlockPos dial : row) {
					int guard = 0;
					while (level.getBlockState(dial).getValue(RuneDialBlock.GLYPH) != RuneDialBlock.keyGlyph(level, dial) && guard++ < 4) {
						RuneDialBlock.turn(level, dial);
					}
				}
				dials++;
			}
			for (List<BlockPos> presses : dungeon.runeSolutions) {
				for (BlockPos press : presses) {
					RuneTileBlock.press(level, press);
				}
				runes++;
			}
			for (BlockPos seal : dungeon.seals) {
				helper.assertTrue(level.getBlockState(seal).isAir(), "seal still shut at " + seal + " in dungeon " + i);
			}
			// Roll every chest's loot to check the tables load.
			for (BlockPos pos : BlockPos.betweenClosed(corner.offset(0, 1, 0), corner.offset(DungeonBuilder.SIZE, 2, DungeonBuilder.SIZE))) {
				BlockEntity be = level.getBlockEntity(pos);
				if (be instanceof RandomizableContainer container && be instanceof Container inventory) {
					container.unpackLootTable(null);
					int items = 0;
					for (int s = 0; s < inventory.getContainerSize(); s++) {
						if (!inventory.getItem(s).isEmpty()) items++;
					}
					helper.assertTrue(items > 0, "empty chest at " + pos);
					vaultItems += items;
				}
			}
		}
		System.out.println("DUNGEON solved dials=" + dials + " runes=" + runes + " chest stacks=" + vaultItems);
		helper.assertTrue(dials > 0 && runes > 0, "no puzzles generated in 8 dungeons");
		helper.succeed();
	}

	@GameTest
	public void wrongDialsStayShut(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		BlockPos dial = helper.absolutePos(new BlockPos(1, 2, 1));
		BlockPos seal = helper.absolutePos(new BlockPos(1, 3, 2));
		level.setBlock(dial.below(), ModBlocks.RUNE_KEY.defaultBlockState().setValue(RuneDialBlock.GLYPH, 2), 3);
		level.setBlock(dial, ModBlocks.RUNE_DIAL.defaultBlockState(), 3);
		level.setBlock(seal, ModBlocks.VAULT_SEAL.defaultBlockState(), 3);
		RuneDialBlock.turn(level, dial);
		helper.assertTrue(level.getBlockState(seal).is(ModBlocks.VAULT_SEAL), "opened on wrong glyph");
		RuneDialBlock.turn(level, dial);
		helper.assertTrue(level.getBlockState(seal).isAir(), "didn't open on right glyph");
		helper.succeed();
	}

	@GameTest
	public void reinforcedIsSlow(GameTestHelper helper) {
		BlockPos pos = helper.absolutePos(new BlockPos(1, 1, 1));
		helper.getLevel().setBlock(pos, ModBlocks.REINFORCED_STONE_BRICKS.defaultBlockState(), 3);
		float hardness = helper.getLevel().getBlockState(pos).getDestroySpeed(helper.getLevel(), pos);
		float seal = ModBlocks.VAULT_SEAL.defaultBlockState().getDestroySpeed(helper.getLevel(), pos);
		System.out.println("DUNGEON hardness reinforced=" + hardness + " seal=" + seal);
		helper.assertTrue(hardness == 100f && seal < 0, "hardness " + hardness + " " + seal);
		helper.succeed();
	}

	@GameTest(maxTicks = 200)
	public void vanillaMonsterRoomsReplaced(GameTestHelper helper) {
		var registry = helper.getLevel().registryAccess().lookupOrThrow(Registries.PLACED_FEATURE);
		for (String name : List.of("monster_room", "monster_room_deep")) {
			PlacedFeature placed = registry.getValue(Identifier.withDefaultNamespace(name));
			helper.assertTrue(placed != null, "no placed feature " + name);
			System.out.println("DUNGEON placed " + name + " -> " + placed.feature().value());
			helper.assertTrue(placed.feature().value() instanceof SpawnerDungeonFeature, name + " not replaced");
		}
		helper.succeed();
	}

	@GameTest(maxTicks = 200)
	public void trapsSpring(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		// A walled 5x5 pad for each trap.
		for (int x = 0; x < 7; x++) {
			for (int z = 0; z < 7; z++) {
				level.setBlock(helper.absolutePos(new BlockPos(x, 1, z)), ModBlocks.REINFORCED_STONE_BRICKS.defaultBlockState(), 3);
				for (int y = 2; y <= 4; y++) {
					boolean edge = x == 0 || z == 0 || x == 6 || z == 6;
					level.setBlock(helper.absolutePos(new BlockPos(x, y, z)), edge ? ModBlocks.REINFORCED_STONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState(), 3);
				}
			}
		}
		BlockPos pad = helper.absolutePos(new BlockPos(3, 1, 3));
		ServerPlayer player = player(helper, Vec3.atBottomCenterOf(pad.above()));
		AABB box = new AABB(pad).inflate(9);
		helper.startSequence().thenIdle(100).thenExecute(() -> runTraps(helper, level, pad, player, box)).thenSucceed();
	}

	private static void runTraps(GameTestHelper helper, ServerLevel level, BlockPos pad, ServerPlayer player, AABB box) {
		StringBuilder report = new StringBuilder();
		boolean ok = true;
		for (TrapType type : TrapType.values()) {
			player.setHealth(player.getMaxHealth());
			player.removeAllEffects();
			player.clearFire();
			player.invulnerableTime = 0;
			player.snapTo(pad.getX() + 0.5, pad.getY() + 1, pad.getZ() + 0.5);
			BlockState state = ModBlocks.TRAP_FLOOR.defaultBlockState().setValue(TrapFloorBlock.TRAP, type);
			level.setBlock(pad, state, 3);
			ModBlocks.TRAP_FLOOR.stepOn(level, pad, state, player);
			boolean went = switch (type) {
				case ARROWS -> level.getEntitiesOfClass(Entity.class, box, e -> e.getType() == EntityTypes.ARROW).size() >= 6;
				case FLAME -> player.isOnFire() && player.getHealth() < player.getMaxHealth();
				case POISON -> player.hasEffect(MobEffects.POISON) && player.hasEffect(MobEffects.WITHER);
				case AMBUSH -> level.getEntitiesOfClass(Entity.class, box, e -> e.getType() == EntityTypes.CAVE_SPIDER).size() > 0;
				case PIT -> level.getBlockState(pad).isAir();
				case CRUSH -> level.getEntitiesOfClass(Entity.class, box, e -> e.getType() == EntityTypes.FALLING_BLOCK).size() > 0;
				case BLAST -> player.getHealth() < player.getMaxHealth();
			};
			report.append(type).append('=').append(went).append(" hp=").append(player.getHealth()).append(' ');
			ok &= went;
		}
		System.out.println("DUNGEON traps " + report);
		helper.assertTrue(ok, "a trap didn't go off: " + report);
	}
}
