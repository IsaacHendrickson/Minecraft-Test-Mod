package name.modid.world;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootTable;

import name.modid.TestMod;
import name.modid.block.ModBlocks;
import name.modid.block.RuneDialBlock;
import name.modid.block.RuneTileBlock;
import name.modid.block.TrapFloorBlock;
import name.modid.block.TrapType;

/**
 * Builds one spawner dungeon: a cluster of four to seven rooms on a 3 by 3 grid, joined by corridors,
 * all walled, floored and roofed with reinforced stone.
 *
 * <p>Every room gets a type, and each type lays itself out with its own randomness, so no two rooms
 * look the same. Rooms at the end of a branch (with only one door) can become challenge rooms: a vault
 * opened by a rune dial combination or a rune tile puzzle, a trapped-floor gauntlet, or a lava crossing.
 * Corridors may hide traps.
 *
 * <p>The whole dungeon fits in a 39 by 39 block square around the chunk it starts in, so it never
 * writes outside the area world generation allows.
 */
public final class DungeonBuilder {
	// ----- Numbers you can tweak -----
	/** Rooms per dungeon: at least MIN_ROOMS, at most MIN_ROOMS + EXTRA_ROOMS. */
	private static final int MIN_ROOMS = 4;
	private static final int EXTRA_ROOMS = 3;
	/** Chance that a corridor has a trap in it. */
	private static final float CORRIDOR_TRAP_CHANCE = 0.45f;
	/** Chance of an extra corridor that makes a loop. */
	private static final float LOOP_CHANCE = 0.35f;

	public static final ResourceKey<LootTable> VAULT_LOOT = ResourceKey.create(Registries.LOOT_TABLE, TestMod.id("chests/dungeon_vault"));
	public static final ResourceKey<LootTable> ROOM_LOOT = BuiltInLootTables.SIMPLE_DUNGEON;

	/** Grid size and cell size. A cell is 13 blocks: up to 11 blocks of room plus its two walls. */
	public static final int GRID = 3;
	public static final int CELL = 13;
	/** Total width of the dungeon. */
	public static final int SIZE = GRID * CELL;

	public enum RoomType {
		SPAWNER_HALL, CRYPT, LIBRARY, PILLAR_HALL, CAVE_IN, SPIDER_NEST,
		DIAL_VAULT, RUNE_VAULT, GAUNTLET, LAVA_CROSSING
	}

	public static final class Room {
		public final int gx;
		public final int gz;
		public final int cx;
		public final int cz;
		public final EnumSet<Direction> doors = EnumSet.noneOf(Direction.class);
		public RoomType type;
		public int halfX;
		public int halfZ;
		public int height;
		/** The wall the rune tablets are hung on, if this room holds the hint for a dial vault. */
		public Direction hintSide;

		Room(int gx, int gz, int baseX, int baseZ) {
			this.gx = gx;
			this.gz = gz;
			this.cx = baseX + gx * CELL + CELL / 2;
			this.cz = baseZ + gz * CELL + CELL / 2;
		}

		public int minX() {
			return cx - halfX;
		}

		public int maxX() {
			return cx + halfX;
		}

		public int minZ() {
			return cz - halfZ;
		}

		public int maxZ() {
			return cz + halfZ;
		}

		@Override
		public String toString() {
			return type + "@" + gx + "," + gz + " " + (halfX * 2 + 1) + "x" + (halfZ * 2 + 1) + "x" + height + " doors=" + doors;
		}
	}

	private final WorldGenLevel level;
	private final RandomSource random;
	private final int baseX;
	private final int baseZ;
	private final int y0;
	private final Room[][] grid = new Room[GRID][GRID];

	public final List<Room> rooms = new ArrayList<>();
	/** Pairs of joined rooms. */
	public final List<Room[]> corridors = new ArrayList<>();
	/** For each rune tile vault, the tiles that solve it when pressed once each. */
	public final List<List<BlockPos>> runeSolutions = new ArrayList<>();
	/** For each dial vault, its dials in order. */
	public final List<List<BlockPos>> dialRows = new ArrayList<>();
	/** Every vault seal block placed. */
	public final List<BlockPos> seals = new ArrayList<>();
	private final List<BlockPos> pits = new ArrayList<>();
	private final List<int[]> dialSolutions = new ArrayList<>();

	private DungeonBuilder(WorldGenLevel level, RandomSource random, int baseX, int y0, int baseZ) {
		this.level = level;
		this.random = random;
		this.baseX = baseX;
		this.y0 = y0;
		this.baseZ = baseZ;
	}

	/**
	 * Builds a dungeon whose north-west corner is at {@code corner}, with its floor at {@code corner}'s height.
	 * Doesn't check whether the spot is any good: see {@link SpawnerDungeonFeature} for that.
	 */
	public static DungeonBuilder build(WorldGenLevel level, RandomSource random, BlockPos corner) {
		DungeonBuilder builder = new DungeonBuilder(level, random, corner.getX(), corner.getY(), corner.getZ());
		builder.planRooms();
		builder.planTypes();
		builder.planSizes();
		builder.planHints();
		builder.buildShells();
		for (Room room : builder.rooms) {
			builder.decorate(room);
		}
		builder.corridorTraps();
		builder.placeHints();
		builder.digPits();
		return builder;
	}

	// ---------------------------------------------------------------- planning

	private void planRooms() {
		int target = MIN_ROOMS + random.nextInt(EXTRA_ROOMS + 1);
		addRoom(random.nextInt(GRID), random.nextInt(GRID));
		while (rooms.size() < target) {
			List<int[]> frontier = new ArrayList<>();
			for (Room room : rooms) {
				for (Direction direction : Direction.Plane.HORIZONTAL) {
					int gx = room.gx + direction.getStepX();
					int gz = room.gz + direction.getStepZ();
					if (inGrid(gx, gz) && grid[gx][gz] == null) {
						frontier.add(new int[] {room.gx, room.gz, gx, gz});
					}
				}
			}
			int[] pick = frontier.get(random.nextInt(frontier.size()));
			Room room = addRoom(pick[2], pick[3]);
			join(grid[pick[0]][pick[1]], room);
		}
		if (random.nextFloat() < LOOP_CHANCE) {
			List<Room[]> options = new ArrayList<>();
			for (Room room : rooms) {
				for (Direction direction : List.of(Direction.EAST, Direction.SOUTH)) {
					int gx = room.gx + direction.getStepX();
					int gz = room.gz + direction.getStepZ();
					if (inGrid(gx, gz) && grid[gx][gz] != null && !room.doors.contains(direction)) {
						options.add(new Room[] {room, grid[gx][gz]});
					}
				}
			}
			if (!options.isEmpty()) {
				Room[] pick = options.get(random.nextInt(options.size()));
				join(pick[0], pick[1]);
			}
		}
	}

	private Room addRoom(int gx, int gz) {
		Room room = new Room(gx, gz, baseX, baseZ);
		grid[gx][gz] = room;
		rooms.add(room);
		return room;
	}

	private void join(Room a, Room b) {
		Direction toB = b.gx > a.gx ? Direction.EAST : b.gx < a.gx ? Direction.WEST : b.gz > a.gz ? Direction.SOUTH : Direction.NORTH;
		a.doors.add(toB);
		b.doors.add(toB.getOpposite());
		corridors.add(new Room[] {a, b});
	}

	private static boolean inGrid(int gx, int gz) {
		return gx >= 0 && gz >= 0 && gx < GRID && gz < GRID;
	}

	private void planTypes() {
		List<Room> leaves = new ArrayList<>();
		for (Room room : rooms) {
			if (room.doors.size() == 1) {
				leaves.add(room);
			}
		}
		shuffle(leaves);

		// At least one real puzzle vault, then maybe a couple more challenge rooms.
		List<RoomType> puzzles = new ArrayList<>(List.of(RoomType.DIAL_VAULT, RoomType.RUNE_VAULT));
		shuffle(puzzles);
		List<RoomType> challenges = new ArrayList<>(List.of(puzzles.get(1), RoomType.GAUNTLET, RoomType.LAVA_CROSSING));
		shuffle(challenges);
		challenges.addFirst(puzzles.get(0));
		int count = Math.min(leaves.size(), 1 + random.nextInt(3));
		for (int i = 0; i < count; i++) {
			leaves.get(i).type = challenges.get(i);
		}

		// The best connected room left over is the main spawner hall.
		Room hall = null;
		for (Room room : rooms) {
			if (room.type == null && (hall == null || room.doors.size() > hall.doors.size())) {
				hall = room;
			}
		}
		if (hall != null) {
			hall.type = RoomType.SPAWNER_HALL;
		}

		List<RoomType> others = new ArrayList<>(List.of(RoomType.CRYPT, RoomType.LIBRARY, RoomType.PILLAR_HALL, RoomType.CAVE_IN, RoomType.SPIDER_NEST));
		shuffle(others);
		int next = 0;
		for (Room room : rooms) {
			if (room.type == null) {
				room.type = others.get(next++ % others.size());
			}
		}
	}

	private void planSizes() {
		for (Room room : rooms) {
			boolean big = switch (room.type) {
				case SPAWNER_HALL, DIAL_VAULT, RUNE_VAULT, GAUNTLET, LAVA_CROSSING -> true;
				default -> false;
			};
			int min = big ? 4 : 3;
			room.halfX = min + random.nextInt(6 - min);
			room.halfZ = min + random.nextInt(6 - min);
			room.height = (big ? 5 : 4) + random.nextInt(big ? 2 : 3);
		}
	}

	/** Picks a wall in another room to carry each dial vault's hint, before rooms are decorated. */
	private void planHints() {
		for (Room vault : rooms) {
			if (vault.type != RoomType.DIAL_VAULT) {
				continue;
			}
			Room host = null;
			Direction side = null;
			List<Room> candidates = new ArrayList<>(rooms);
			shuffle(candidates);
			candidates.sort((a, b) -> Boolean.compare(b.type == RoomType.LIBRARY, a.type == RoomType.LIBRARY));
			for (Room room : candidates) {
				if (room == vault || room.hintSide != null) {
					continue;
				}
				Direction free = freeSide(room, null);
				if (free != null) {
					host = room;
					side = free;
					break;
				}
			}
			if (host == null) {
				// Nowhere else: put it on a side wall of the vault room itself.
				host = vault;
				side = freeSide(vault, vault.doors.iterator().next().getOpposite());
			}
			if (side != null) {
				host.hintSide = side;
				hintHosts.add(new Object[] {vault, host, side});
			}
		}
	}

	private final List<Object[]> hintHosts = new ArrayList<>();

	private Direction freeSide(Room room, Direction avoid) {
		List<Direction> sides = new ArrayList<>();
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			if (!room.doors.contains(direction) && direction != avoid) {
				sides.add(direction);
			}
		}
		// A vault's alcove takes the wall opposite its door.
		if (room.type == RoomType.DIAL_VAULT || room.type == RoomType.RUNE_VAULT) {
			sides.remove(room.doors.iterator().next().getOpposite());
		}
		return sides.isEmpty() ? null : sides.get(random.nextInt(sides.size()));
	}

	// ---------------------------------------------------------------- shells

	private void buildShells() {
		for (Room room : rooms) {
			fillWalls(room.minX() - 1, 0, room.minZ() - 1, room.maxX() + 1, room.height + 1, room.maxZ() + 1);
		}
		for (Room[] pair : corridors) {
			corridorBox(pair[0], pair[1], true);
		}
		for (Room room : rooms) {
			fill(room.minX(), 1, room.minZ(), room.maxX(), room.height, room.maxZ(), Blocks.AIR.defaultBlockState());
		}
		for (Room[] pair : corridors) {
			corridorBox(pair[0], pair[1], false);
		}
	}

	/** The shell (walls) or the inside (air) of the corridor between two neighbouring rooms. */
	private void corridorBox(Room a, Room b, boolean shell) {
		if (a.gx > b.gx || a.gz > b.gz) {
			Room swap = a;
			a = b;
			b = swap;
		}
		int pad = shell ? 2 : 1;
		int top = shell ? 4 : 3;
		int bottom = shell ? 0 : 1;
		if (a.gx != b.gx) {
			int x1 = a.maxX() + 1;
			int x2 = b.minX() - 1;
			if (shell) {
				fillWalls(x1, bottom, a.cz - pad, x2, top, a.cz + pad);
			} else {
				fill(x1, bottom, a.cz - pad, x2, top, a.cz + pad, Blocks.AIR.defaultBlockState());
				if (random.nextFloat() < 0.3f) {
					set(new BlockPos(x1 + random.nextInt(x2 - x1 + 1), y0 + 3, a.cz + random.nextInt(3) - 1), Blocks.COBWEB.defaultBlockState());
				}
			}
		} else {
			int z1 = a.maxZ() + 1;
			int z2 = b.minZ() - 1;
			if (shell) {
				fillWalls(a.cx - pad, bottom, z1, a.cx + pad, top, z2);
			} else {
				fill(a.cx - pad, bottom, z1, a.cx + pad, top, z2, Blocks.AIR.defaultBlockState());
				if (random.nextFloat() < 0.3f) {
					set(new BlockPos(a.cx + random.nextInt(3) - 1, y0 + 3, z1 + random.nextInt(z2 - z1 + 1)), Blocks.COBWEB.defaultBlockState());
				}
			}
		}
	}

	private void corridorTraps() {
		for (Room[] pair : corridors) {
			if (random.nextFloat() >= CORRIDOR_TRAP_CHANCE) {
				continue;
			}
			Room a = pair[0];
			Room b = pair[1];
			if (a.gx > b.gx || a.gz > b.gz) {
				Room swap = a;
				a = b;
				b = swap;
			}
			BlockPos at;
			if (a.gx != b.gx) {
				int x1 = a.maxX() + 2;
				int x2 = b.minX() - 2;
				if (x2 < x1) {
					continue;
				}
				at = new BlockPos(x1 + random.nextInt(x2 - x1 + 1), y0, a.cz);
			} else {
				int z1 = a.maxZ() + 2;
				int z2 = b.minZ() - 2;
				if (z2 < z1) {
					continue;
				}
				at = new BlockPos(a.cx, y0, z1 + random.nextInt(z2 - z1 + 1));
			}
			TrapType[] types = TrapType.values();
			trap(at, types[random.nextInt(types.length)]);
		}
	}

	// ---------------------------------------------------------------- rooms

	private void decorate(Room room) {
		switch (room.type) {
			case SPAWNER_HALL -> spawnerHall(room);
			case CRYPT -> crypt(room);
			case LIBRARY -> library(room);
			case PILLAR_HALL -> pillarHall(room);
			case CAVE_IN -> caveIn(room);
			case SPIDER_NEST -> spiderNest(room);
			case DIAL_VAULT -> dialVault(room);
			case RUNE_VAULT -> runeVault(room);
			case GAUNTLET -> gauntlet(room);
			case LAVA_CROSSING -> lavaCrossing(room);
		}
	}

	private void spawnerHall(Room room) {
		EntityType<?>[] mobs = {EntityTypes.ZOMBIE, EntityTypes.ZOMBIE, EntityTypes.SKELETON, EntityTypes.SPIDER};
		BlockPos center = new BlockPos(room.cx, y0 + 1, room.cz);
		spawner(center, mobs[random.nextInt(mobs.length)]);
		// A ring of mossy floor round the spawner, and four pillars at a random spread.
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			set(center.below().relative(direction), ModBlocks.MOSSY_REINFORCED_STONE_BRICKS.defaultBlockState());
		}
		int a = 2 + random.nextInt(Math.max(1, room.halfX - 2));
		int b = 2 + random.nextInt(Math.max(1, room.halfZ - 2));
		for (int sx = -1; sx <= 1; sx += 2) {
			for (int sz = -1; sz <= 1; sz += 2) {
				pillar(room, room.cx + sx * a, room.cz + sz * b, ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState());
			}
		}
		chestsByWalls(room, 2, ROOM_LOOT);
		cobwebs(room, 3 + random.nextInt(5));
	}

	private void crypt(Room room) {
		boolean alongX = random.nextBoolean();
		List<BlockPos> tombs = new ArrayList<>();
		int offU = random.nextInt(2);
		int offV = random.nextInt(3);
		for (int x = room.minX() + 1 + offU; x <= room.maxX() - 1; x += alongX ? 3 : 2) {
			for (int z = room.minZ() + 1 + offV; z <= room.maxZ() - 1; z += alongX ? 2 : 3) {
				BlockPos first = new BlockPos(x, y0 + 1, z);
				BlockPos second = alongX ? first.east() : first.south();
				if (free(room, first) && free(room, second) && inside(room, second)) {
					tombs.add(first);
					set(first, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
					set(second, Blocks.POLISHED_DEEPSLATE.defaultBlockState());
					if (random.nextFloat() < 0.4f) {
						set(first.above(), Blocks.SKELETON_SKULL.defaultBlockState());
					}
				}
			}
		}
		EntityType<?> mob = random.nextFloat() < 0.3f ? EntityTypes.STRAY : EntityTypes.SKELETON;
		if (tombs.isEmpty()) {
			BlockPos spot = randomFree(room);
			if (spot != null) {
				spawner(spot, mob);
			}
		} else {
			BlockPos tomb = tombs.get(random.nextInt(tombs.size()));
			set(tomb.above(), Blocks.AIR.defaultBlockState());
			spawner(tomb, mob);
		}
		for (int i = 0; i < 3 + random.nextInt(4); i++) {
			BlockPos spot = randomFree(room);
			if (spot != null) {
				set(spot, Blocks.BONE_BLOCK.defaultBlockState());
			}
		}
		chestsByWalls(room, 1, ROOM_LOOT);
		cobwebs(room, 2 + random.nextInt(4));
	}

	private void library(Room room) {
		int top = Math.min(3, room.height - 1);
		for (int x = room.minX(); x <= room.maxX(); x++) {
			for (int z = room.minZ(); z <= room.maxZ(); z++) {
				Direction side = wallSide(room, x, z);
				if (side == null || side == room.hintSide || !free(room, new BlockPos(x, y0 + 1, z))) {
					continue;
				}
				int height = random.nextFloat() < 0.15f ? 1 + random.nextInt(top) : top;
				for (int y = 1; y <= height; y++) {
					set(new BlockPos(x, y0 + y, z), Blocks.BOOKSHELF.defaultBlockState());
				}
			}
		}
		// A few shelves knocked over in the middle of the room.
		for (int i = 0; i < 2 + random.nextInt(3); i++) {
			BlockPos spot = randomFree(room);
			if (spot != null) {
				set(spot, Blocks.BOOKSHELF.defaultBlockState());
			}
		}
		BlockPos lectern = randomFree(room);
		if (lectern != null) {
			set(lectern, Blocks.LECTERN.defaultBlockState());
		}
		chestsByWalls(room, 1, ROOM_LOOT);
		cobwebs(room, 4 + random.nextInt(5));
	}

	private void pillarHall(Room room) {
		int spacing = 2 + random.nextInt(2);
		int offX = random.nextInt(spacing);
		int offZ = random.nextInt(spacing);
		BlockState pillar = random.nextBoolean() ? ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState() : ModBlocks.REINFORCED_STONE_BRICKS.defaultBlockState();
		for (int x = room.minX() + 1 + offX; x <= room.maxX() - 1; x += spacing) {
			for (int z = room.minZ() + 1 + offZ; z <= room.maxZ() - 1; z += spacing) {
				pillar(room, x, z, pillar);
			}
		}
		// Traps on the floor, often right in the walkways.
		int traps = 2 + random.nextInt(3);
		for (int i = 0; i < traps; i++) {
			int x = room.minX() + random.nextInt(room.halfX * 2 + 1);
			int z = room.minZ() + random.nextInt(room.halfZ * 2 + 1);
			if (level.getBlockState(new BlockPos(x, y0 + 1, z)).isAir()) {
				TrapType[] types = TrapType.values();
				trap(new BlockPos(x, y0, z), types[random.nextInt(types.length)]);
			}
		}
		if (random.nextBoolean()) {
			BlockPos spot = randomFree(room);
			if (spot != null) {
				spawner(spot, EntityTypes.ZOMBIE);
			}
		}
		chestsByWalls(room, 1, ROOM_LOOT);
		cobwebs(room, 2 + random.nextInt(3));
	}

	private void caveIn(Room room) {
		BlockState[] rubble = {Blocks.COBBLESTONE.defaultBlockState(), Blocks.MOSSY_COBBLESTONE.defaultBlockState(),
				Blocks.ANDESITE.defaultBlockState(), Blocks.TUFF.defaultBlockState(), Blocks.GRAVEL.defaultBlockState()};
		// One corner has caved in completely.
		int cornerX = random.nextBoolean() ? room.minX() : room.maxX();
		int cornerZ = random.nextBoolean() ? room.minZ() : room.maxZ();
		int reach = 2 + random.nextInt(2);
		for (int x = room.minX(); x <= room.maxX(); x++) {
			for (int z = room.minZ(); z <= room.maxZ(); z++) {
				int distance = Math.abs(x - cornerX) + Math.abs(z - cornerZ);
				int height = room.height - distance * room.height / (reach + 1);
				BlockPos floor = new BlockPos(x, y0 + 1, z);
				if (height <= 0 || !free(room, floor)) {
					continue;
				}
				for (int y = 1; y <= height; y++) {
					set(new BlockPos(x, y0 + y, z), rubble[random.nextInt(rubble.length)]);
				}
			}
		}
		// Loose piles elsewhere.
		for (int i = 0; i < 3 + random.nextInt(3); i++) {
			BlockPos spot = randomFree(room);
			if (spot == null) {
				continue;
			}
			int height = 1 + random.nextInt(2);
			for (int y = 0; y < height; y++) {
				set(spot.above(y), rubble[random.nextInt(rubble.length - 1)]);
			}
			for (Direction direction : Direction.Plane.HORIZONTAL) {
				if (random.nextBoolean() && free(room, spot.relative(direction))) {
					set(spot.relative(direction), rubble[random.nextInt(rubble.length - 1)]);
				}
			}
		}
		BlockPos spot = randomFree(room);
		if (spot != null) {
			spawner(spot, random.nextBoolean() ? EntityTypes.ZOMBIE : EntityTypes.HUSK);
		}
		chestsByWalls(room, 1, ROOM_LOOT);
		cobwebs(room, 3 + random.nextInt(3));
	}

	private void spiderNest(Room room) {
		for (int x = room.minX(); x <= room.maxX(); x++) {
			for (int z = room.minZ(); z <= room.maxZ(); z++) {
				for (int y = 1; y <= room.height; y++) {
					BlockPos pos = new BlockPos(x, y0 + y, z);
					// Thicker webs up high and in the corners, and fewer in the walkways.
					float chance = 0.08f + 0.1f * y / room.height + (wallSide(room, x, z) != null ? 0.12f : 0f);
					if (!free(room, new BlockPos(x, y0 + 1, z))) {
						chance *= y > 2 ? 0.6f : 0.15f;
					}
					if (random.nextFloat() < chance) {
						set(pos, Blocks.COBWEB.defaultBlockState());
					}
				}
			}
		}
		BlockPos spot = randomFree(room);
		if (spot != null) {
			spawner(spot, EntityTypes.CAVE_SPIDER);
		}
		chestsByWalls(room, 1, ROOM_LOOT);
	}

	// ---------------------------------------------------------------- challenge rooms

	private void dialVault(Room room) {
		Direction back = room.doors.iterator().next().getOpposite();
		alcove(room, back);
		int[] solution = new int[4];
		do {
			int changed = 0;
			for (int i = 0; i < solution.length; i++) {
				solution[i] = random.nextInt(RuneDialBlock.GLYPHS);
				if (solution[i] != 0) {
					changed++;
				}
			}
			if (changed >= 2) {
				break;
			}
		} while (true);
		// Gold block marks where the row starts, then the four dials, each with its key hidden under it.
		set(at(room, back, -2, 4, 1), Blocks.GOLD_BLOCK.defaultBlockState());
		List<BlockPos> dials = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			BlockPos dial = at(room, back, i - 1, 4, 1);
			set(dial, ModBlocks.RUNE_DIAL.defaultBlockState());
			set(dial.below(), ModBlocks.RUNE_KEY.defaultBlockState().setValue(RuneDialBlock.GLYPH, solution[i]));
			dials.add(dial);
		}
		dialRows.add(dials);
		dialSolutions.add(solution);
		vaultDressing(room, back);
	}

	private void runeVault(Room room) {
		Direction back = room.doors.iterator().next().getOpposite();
		alcove(room, back);
		int n = random.nextBoolean() ? 3 : 4;
		int u0 = -(n / 2);
		BlockPos[][] tiles = new BlockPos[n][n];
		for (int i = 0; i < n; i++) {
			for (int j = 0; j < n; j++) {
				tiles[i][j] = at(room, back, u0 + i, 4 + j, 0);
			}
		}
		// Start solved (all lit) and press random tiles to scramble it; pressing them again solves it.
		Set<BlockPos> dark = new HashSet<>();
		List<BlockPos> presses = new ArrayList<>();
		while (dark.isEmpty()) {
			presses.clear();
			for (int i = 0; i < n; i++) {
				for (int j = 0; j < n; j++) {
					if (random.nextFloat() < 0.4f) {
						presses.add(tiles[i][j]);
					}
				}
			}
			Set<BlockPos> all = new HashSet<>();
			for (BlockPos[] row : tiles) {
				all.addAll(List.of(row));
			}
			for (BlockPos press : presses) {
				for (BlockPos flipped : RuneTileBlock.affected(press)) {
					if (all.contains(flipped) && !dark.remove(flipped)) {
						dark.add(flipped);
					}
				}
			}
		}
		for (BlockPos[] row : tiles) {
			for (BlockPos tile : row) {
				set(tile, ModBlocks.RUNE_TILE.defaultBlockState().setValue(RuneTileBlock.LIT, !dark.contains(tile)));
			}
		}
		runeSolutions.add(new ArrayList<>(presses));
		vaultDressing(room, back);
	}

	/** The vault: a sealed 3-wide, 2-deep, 3-high cell against the back wall with treasure inside. */
	private void alcove(Room room, Direction back) {
		Direction in = back.getOpposite();
		for (int u = -2; u <= 2; u++) {
			for (int v = 0; v <= 2; v++) {
				for (int y = 1; y <= 4; y++) {
					set(at(room, back, u, v, y), wall());
				}
			}
		}
		for (int u = -1; u <= 1; u++) {
			for (int y = 1; y <= 3; y++) {
				set(at(room, back, u, 0, y), Blocks.AIR.defaultBlockState());
				set(at(room, back, u, 1, y), Blocks.AIR.defaultBlockState());
				BlockPos seal = at(room, back, u, 2, y);
				set(seal, ModBlocks.VAULT_SEAL.defaultBlockState());
				seals.add(seal);
			}
		}
		if (random.nextBoolean()) {
			chest(at(room, back, 0, 0, 1), in, VAULT_LOOT);
		} else {
			chest(at(room, back, -1, 0, 1), in, VAULT_LOOT);
			chest(at(room, back, 1, 0, 1), in, VAULT_LOOT);
		}
	}

	private void vaultDressing(Room room, Direction back) {
		int alongHalf = back.getAxis() == Direction.Axis.X ? room.halfZ : room.halfX;
		if (alongHalf >= 3) {
			set(at(room, back, -3, 0, 1), Blocks.SOUL_LANTERN.defaultBlockState());
			set(at(room, back, 3, 0, 1), Blocks.SOUL_LANTERN.defaultBlockState());
		}
		cobwebs(room, 1 + random.nextInt(3));
	}

	private void gauntlet(Room room) {
		Direction back = room.doors.iterator().next().getOpposite();
		int depth = depth(room, back);
		int half = back.getAxis() == Direction.Axis.X ? room.halfZ : room.halfX;
		Set<Long> safe = new HashSet<>();
		int u = 0;
		int v = depth - 2;
		int sideways = 0;
		int lastStep = 0;
		safe.add(key(u, v));
		while (v > 1) {
			int step = random.nextInt(3) - 1;
			boolean forward = sideways >= 2 || step == 0 || step == -lastStep || Math.abs(u + step) > half;
			if (forward) {
				v--;
				sideways = 0;
				lastStep = 0;
			} else {
				u += step;
				sideways++;
				lastStep = step;
			}
			safe.add(key(u, v));
		}
		for (int vv = 1; vv <= depth - 2; vv++) {
			for (int uu = -half; uu <= half; uu++) {
				if (safe.contains(key(uu, vv))) {
					continue;
				}
				float roll = random.nextFloat();
				TrapType type = roll < 0.5f ? TrapType.PIT : roll < 0.7f ? TrapType.ARROWS : roll < 0.85f ? TrapType.FLAME : TrapType.POISON;
				trap(at(room, back, uu, vv, 0), type);
			}
		}
		Direction in = back.getOpposite();
		chest(at(room, back, 0, 0, 1), in, VAULT_LOOT);
		set(at(room, back, -1, 0, 1), ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState());
		set(at(room, back, 1, 0, 1), ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState());
	}

	private void lavaCrossing(Room room) {
		Direction back = room.doors.iterator().next().getOpposite();
		int depth = depth(room, back);
		int half = back.getAxis() == Direction.Axis.X ? room.halfZ : room.halfX;
		// Line the pit so the lava can't leak into caves, then fill it two deep.
		for (int u = -half - 1; u <= half + 1; u++) {
			for (int v = 1; v <= depth - 1; v++) {
				for (int y = -3; y <= -1; y++) {
					set(at(room, back, u, v, y), wall());
				}
			}
		}
		for (int u = -half; u <= half; u++) {
			for (int v = 2; v <= depth - 2; v++) {
				set(at(room, back, u, v, -1), Blocks.LAVA.defaultBlockState());
				set(at(room, back, u, v, 0), Blocks.LAVA.defaultBlockState());
			}
		}
		// Stepping stones one jump apart, wandering from the door to the far ledge.
		int u = 0;
		for (int v = depth - 3; v >= 2; v -= 2) {
			u = Math.clamp(u + random.nextInt(3) - 1, -half, half);
			set(at(room, back, u, v, -1), wall());
			set(at(room, back, u, v, 0), ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState());
		}
		// A couple of stones that lead nowhere.
		for (int i = 0; i < 2; i++) {
			int du = random.nextInt(half * 2 + 1) - half;
			int dv = 2 + random.nextInt(Math.max(1, depth - 4));
			set(at(room, back, du, dv, 0), ModBlocks.REINFORCED_STONE_BRICKS.defaultBlockState());
		}
		Direction in = back.getOpposite();
		chest(at(room, back, 0, 0, 1), in, VAULT_LOOT);
	}

	// ---------------------------------------------------------------- hints

	private void placeHints() {
		for (Object[] entry : hintHosts) {
			Room vault = (Room) entry[0];
			Room host = (Room) entry[1];
			Direction side = (Direction) entry[2];
			int[] solution = dialSolutions.get(rooms.stream().filter(r -> r.type == RoomType.DIAL_VAULT).toList().indexOf(vault));
			// Hung in the wall itself (one block behind the room's edge), at eye height.
			set(at(host, side, -2, -1, 2), Blocks.GOLD_BLOCK.defaultBlockState());
			for (int i = 0; i < solution.length; i++) {
				set(at(host, side, i - 1, -1, 2), ModBlocks.RUNE_TABLET.defaultBlockState().setValue(RuneDialBlock.GLYPH, solution[i]));
			}
			// Clear anything stood in front of the tablets.
			for (int i = -2; i <= 2; i++) {
				for (int y = 1; y <= 3; y++) {
					BlockPos front = at(host, side, i, 0, y);
					BlockState state = level.getBlockState(front);
					if (!state.is(Blocks.SPAWNER) && !state.is(Blocks.CHEST) && !state.is(ModBlocks.VAULT_SEAL)) {
						set(front, Blocks.AIR.defaultBlockState());
					}
				}
			}
		}
	}

	// ---------------------------------------------------------------- traps

	private void trap(BlockPos floor, TrapType type) {
		set(floor, ModBlocks.TRAP_FLOOR.defaultBlockState().setValue(TrapFloorBlock.TRAP, type));
		if (type == TrapType.PIT) {
			pits.add(floor);
		}
	}

	/** Digs a lined pit under every pit trap, with magma at the bottom and a ladder out. */
	private void digPits() {
		Set<BlockPos> pitSet = new HashSet<>(pits);
		for (BlockPos pit : pits) {
			for (BlockPos pos : BlockPos.betweenClosed(pit.offset(-1, -5, -1), pit.offset(1, -1, 1))) {
				BlockPos column = new BlockPos(pos.getX(), pit.getY(), pos.getZ());
				if (!pitSet.contains(column)) {
					set(pos.immutable(), wall());
				}
			}
		}
		for (BlockPos pit : pits) {
			set(pit.below(4), Blocks.MAGMA_BLOCK.defaultBlockState());
			Direction ladderWall = null;
			for (Direction direction : Direction.Plane.HORIZONTAL) {
				if (!pitSet.contains(pit.relative(direction))) {
					ladderWall = direction;
					break;
				}
			}
			for (int y = 1; y <= 3; y++) {
				BlockPos pos = pit.below(y);
				if (ladderWall != null) {
					set(pos, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, ladderWall.getOpposite()));
				} else {
					set(pos, Blocks.AIR.defaultBlockState());
				}
			}
		}
	}

	// ---------------------------------------------------------------- helpers

	/**
	 * A position in a room, measured from one of its walls: {@code back} is the wall, {@code u} runs along
	 * it (0 is the middle), {@code v} is how far into the room (0 is right against the wall, -1 is the wall
	 * itself), and {@code y} is height above the floor (0 is the floor block).
	 */
	private BlockPos at(Room room, Direction back, int u, int v, int y) {
		Direction in = back.getOpposite();
		Direction along = back.getClockWise();
		int depthHalf = back.getAxis() == Direction.Axis.X ? room.halfX : room.halfZ;
		int x = room.cx + back.getStepX() * depthHalf + in.getStepX() * v + along.getStepX() * u;
		int z = room.cz + back.getStepZ() * depthHalf + in.getStepZ() * v + along.getStepZ() * u;
		return new BlockPos(x, y0 + y, z);
	}

	private static int depth(Room room, Direction back) {
		return (back.getAxis() == Direction.Axis.X ? room.halfX : room.halfZ) * 2 + 1;
	}

	private static long key(int u, int v) {
		return ((long) u << 32) ^ (v & 0xffffffffL);
	}

	/** Whether a spot is inside the room and off the walkways that join its doors. */
	private boolean free(Room room, BlockPos pos) {
		if (!inside(room, pos)) {
			return false;
		}
		int dx = pos.getX() - room.cx;
		int dz = pos.getZ() - room.cz;
		for (Direction door : room.doors) {
			if (door.getAxis() == Direction.Axis.X && Math.abs(dz) <= 1 && Integer.signum(dx) != -door.getStepX()) {
				return false;
			}
			if (door.getAxis() == Direction.Axis.Z && Math.abs(dx) <= 1 && Integer.signum(dz) != -door.getStepZ()) {
				return false;
			}
		}
		if (room.hintSide != null) {
			Direction side = room.hintSide;
			int along = side.getAxis() == Direction.Axis.X ? dz : dx;
			int toWall = side.getAxis() == Direction.Axis.X ? (side.getStepX() > 0 ? room.maxX() - pos.getX() : pos.getX() - room.minX())
					: (side.getStepZ() > 0 ? room.maxZ() - pos.getZ() : pos.getZ() - room.minZ());
			if (Math.abs(along) <= 2 && toWall == 0) {
				return false;
			}
		}
		return level.getBlockState(pos).isAir();
	}

	private static boolean inside(Room room, BlockPos pos) {
		return pos.getX() >= room.minX() && pos.getX() <= room.maxX() && pos.getZ() >= room.minZ() && pos.getZ() <= room.maxZ();
	}

	/** Which wall a floor cell is up against, if any. */
	private static Direction wallSide(Room room, int x, int z) {
		if (x == room.minX()) {
			return Direction.WEST;
		}
		if (x == room.maxX()) {
			return Direction.EAST;
		}
		if (z == room.minZ()) {
			return Direction.NORTH;
		}
		if (z == room.maxZ()) {
			return Direction.SOUTH;
		}
		return null;
	}

	private BlockPos randomFree(Room room) {
		for (int attempt = 0; attempt < 30; attempt++) {
			BlockPos pos = new BlockPos(room.minX() + random.nextInt(room.halfX * 2 + 1), y0 + 1, room.minZ() + random.nextInt(room.halfZ * 2 + 1));
			if (free(room, pos)) {
				return pos;
			}
		}
		return null;
	}

	private void chestsByWalls(Room room, int count, ResourceKey<LootTable> loot) {
		int placed = 0;
		for (int attempt = 0; attempt < 40 && placed < count; attempt++) {
			BlockPos pos = new BlockPos(room.minX() + random.nextInt(room.halfX * 2 + 1), y0 + 1, room.minZ() + random.nextInt(room.halfZ * 2 + 1));
			Direction side = wallSide(room, pos.getX(), pos.getZ());
			if (side != null && free(room, pos)) {
				chest(pos, side.getOpposite(), loot);
				placed++;
			}
		}
	}

	private void cobwebs(Room room, int count) {
		for (int i = 0; i < count; i++) {
			BlockPos floor = randomFree(room);
			if (floor != null) {
				int y = random.nextFloat() < 0.6f ? room.height : 1 + random.nextInt(room.height);
				BlockPos pos = new BlockPos(floor.getX(), y0 + y, floor.getZ());
				if (level.getBlockState(pos).isAir()) {
					set(pos, Blocks.COBWEB.defaultBlockState());
				}
			}
		}
	}

	private void pillar(Room room, int x, int z, BlockState state) {
		BlockPos base = new BlockPos(x, y0 + 1, z);
		if (!free(room, base)) {
			return;
		}
		for (int y = 1; y <= room.height; y++) {
			set(new BlockPos(x, y0 + y, z), state);
		}
	}

	private void spawner(BlockPos pos, EntityType<?> type) {
		set(pos, Blocks.SPAWNER.defaultBlockState());
		if (level.getBlockEntity(pos) instanceof SpawnerBlockEntity spawner) {
			spawner.setEntityId(type, random);
		}
	}

	private void chest(BlockPos pos, Direction facing, ResourceKey<LootTable> loot) {
		set(pos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, facing));
		RandomizableContainer.setBlockEntityLootTable(level, random, pos, loot);
	}

	private BlockState wall() {
		return random.nextFloat() < 0.15f ? ModBlocks.MOSSY_REINFORCED_STONE_BRICKS.defaultBlockState() : ModBlocks.REINFORCED_STONE_BRICKS.defaultBlockState();
	}

	private void fillWalls(int x1, int y1, int z1, int x2, int y2, int z2) {
		for (int x = x1; x <= x2; x++) {
			for (int y = y1; y <= y2; y++) {
				for (int z = z1; z <= z2; z++) {
					set(new BlockPos(x, y0 + y, z), wall());
				}
			}
		}
	}

	private void fill(int x1, int y1, int z1, int x2, int y2, int z2, BlockState state) {
		for (int x = x1; x <= x2; x++) {
			for (int y = y1; y <= y2; y++) {
				for (int z = z1; z <= z2; z++) {
					set(new BlockPos(x, y0 + y, z), state);
				}
			}
		}
	}

	private void set(BlockPos pos, BlockState state) {
		level.setBlock(pos, state, Block.UPDATE_CLIENTS);
	}

	private <T> void shuffle(List<T> list) {
		for (int i = list.size() - 1; i > 0; i--) {
			int j = random.nextInt(i + 1);
			T swap = list.get(i);
			list.set(i, list.get(j));
			list.set(j, swap);
		}
	}
}
