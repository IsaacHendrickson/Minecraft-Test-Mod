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
 * Builds one spawner dungeon: four to seven rooms on a 3 by 3 grid of uneven cells, joined by
 * corridors, all walled, floored and roofed with reinforced stone.
 *
 * <p>Rooms differ in size (5 to 15 blocks across), shape (box, octagon, oval, cross or L), ceiling
 * (flat or domed) and floor height (corridors climb or drop between them). Each room also gets a type
 * that furnishes it with its own randomness. Rooms at the end of a branch can become challenge rooms:
 * a vault opened by rune dials set into the walls, a vault opened by a rune tile puzzle, a trapped-floor
 * gauntlet, or a lava crossing. Corridors and some rooms hide traps.
 *
 * <p>The whole dungeon fits in a 45 by 45 block square centred on the chunk it starts in, so it never
 * writes outside the area world generation allows.
 */
public final class DungeonBuilder {
	// ----- Numbers you can tweak -----
	/** Rooms per dungeon: at least MIN_ROOMS, at most MIN_ROOMS + EXTRA_ROOMS. */
	private static final int MIN_ROOMS = 4;
	private static final int EXTRA_ROOMS = 3;
	/** Chance that a corridor has a trap in it. */
	private static final float CORRIDOR_TRAP_CHANCE = 0.6f;
	/** Chance of an extra corridor that makes a loop. */
	private static final float LOOP_CHANCE = 0.35f;
	/** How deep a pit trap drops you before the lava. */
	private static final int PIT_DEPTH = 6;

	public static final ResourceKey<LootTable> VAULT_LOOT = ResourceKey.create(Registries.LOOT_TABLE, TestMod.id("chests/dungeon_vault"));
	public static final ResourceKey<LootTable> ROOM_LOOT = BuiltInLootTables.SIMPLE_DUNGEON;

	public static final int GRID = 3;
	/** Cell sizes to pick from. A cell holds a room plus its two walls. */
	private static final int[] CELL_SIZES = {11, 13, 15, 17};
	/** Largest the whole dungeon may be across. */
	public static final int SIZE = 45;

	/** Marker blocks that pair each rune dial with its hint tablet. */
	private static final Block[] MARKERS = {Blocks.AMETHYST_BLOCK, Blocks.PRISMARINE, Blocks.CRYING_OBSIDIAN, Blocks.SHROOMLIGHT};

	public enum RoomType {
		SPAWNER_HALL, CRYPT, LIBRARY, PILLAR_HALL, CAVE_IN, SPIDER_NEST,
		DIAL_VAULT, RUNE_VAULT, GAUNTLET, LAVA_CROSSING
	}

	public enum Shape {
		BOX, OCTAGON, OVAL, CROSS, L_SHAPE
	}

	public static final class Room {
		public final int gx;
		public final int gz;
		public final int cx;
		public final int cz;
		public final EnumSet<Direction> doors = EnumSet.noneOf(Direction.class);
		public RoomType type;
		public Shape shape = Shape.BOX;
		public int halfX;
		public int halfZ;
		/** Ceiling height above the floor at the walls. */
		public int height;
		/** Extra height at the middle of a domed ceiling. */
		public int dome;
		/** Floor height, relative to the dungeon's base level. */
		public int elevation;
		/** Absolute y of the floor blocks. */
		public int floorY;
		/** For an L-shaped room, which corner is filled in. */
		int cutX = 1;
		int cutZ = 1;
		boolean visited;

		Room(int gx, int gz, int cx, int cz) {
			this.gx = gx;
			this.gz = gz;
			this.cx = cx;
			this.cz = cz;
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

		/** Whether the cell {@code dx, dz} from the room's centre is open floor (not walled in by its shape). */
		public boolean open(int dx, int dz) {
			if (Math.abs(dx) > halfX || Math.abs(dz) > halfZ) {
				return false;
			}
			// The walkways from the centre to each door always stay open.
			for (Direction door : doors) {
				if (door.getAxis() == Direction.Axis.X && Math.abs(dz) <= 1 && Integer.signum(dx) != -door.getStepX()) {
					return true;
				}
				if (door.getAxis() == Direction.Axis.Z && Math.abs(dx) <= 1 && Integer.signum(dz) != -door.getStepZ()) {
					return true;
				}
			}
			return switch (shape) {
				case BOX -> true;
				case OCTAGON -> Math.abs(dx) + Math.abs(dz) <= halfX + halfZ - Math.max(2, Math.min(halfX, halfZ) / 2 + 1);
				case OVAL -> {
					double nx = dx / (halfX + 0.5);
					double nz = dz / (halfZ + 0.5);
					yield nx * nx + nz * nz <= 1.0;
				}
				case CROSS -> Math.abs(dx) <= Math.max(1, halfX / 2) || Math.abs(dz) <= Math.max(1, halfZ / 2);
				case L_SHAPE -> !(dx * cutX >= 2 && dz * cutZ >= 2);
			};
		}

		/** Ceiling height above the floor at a cell. */
		public int ceiling(int dx, int dz) {
			if (dome == 0) {
				return height;
			}
			double nx = dx / (halfX + 1.0);
			double nz = dz / (halfZ + 1.0);
			double fromCentre = Math.min(1.0, Math.sqrt(nx * nx + nz * nz));
			return height + (int) Math.round(dome * (1.0 - fromCentre * fromCentre));
		}

		@Override
		public String toString() {
			return type + "@" + gx + "," + gz + " " + shape + " " + (halfX * 2 + 1) + "x" + (halfZ * 2 + 1) + "x" + height
					+ (dome > 0 ? "+dome" + dome : "") + " elev=" + elevation + " doors=" + doors;
		}
	}

	/** A spot in a wall where something can be set in at eye height, facing into a room. */
	private record WallSlot(BlockPos pos, Direction outward) {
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
	/** For each dial vault, its dials. */
	public final List<List<BlockPos>> dialSets = new ArrayList<>();
	/** For each dial vault, where its hint tablets ended up. */
	public final List<List<BlockPos>> hintTablets = new ArrayList<>();
	/** Every vault seal block placed. */
	public final List<BlockPos> seals = new ArrayList<>();
	private final List<BlockPos> pits = new ArrayList<>();
	private final List<Object[]> pendingHints = new ArrayList<>();

	private DungeonBuilder(WorldGenLevel level, RandomSource random, int baseX, int y0, int baseZ) {
		this.level = level;
		this.random = random;
		this.baseX = baseX;
		this.y0 = y0;
		this.baseZ = baseZ;
	}

	/**
	 * Builds a dungeon in the {@link #SIZE} square whose north-west corner is {@code corner}, with its base
	 * floor level at {@code corner}'s height (rooms can sit two blocks above or below that).
	 * Doesn't check whether the spot is any good: see {@link SpawnerDungeonFeature} for that.
	 */
	public static DungeonBuilder build(WorldGenLevel level, RandomSource random, BlockPos corner) {
		DungeonBuilder builder = new DungeonBuilder(level, random, corner.getX(), corner.getY(), corner.getZ());
		builder.planRooms();
		builder.planTypes();
		builder.planShapes();
		builder.planElevations();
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
		int[] widths = cellSizes();
		int[] depths = cellSizes();
		int[] startX = new int[GRID];
		int[] startZ = new int[GRID];
		int totalX = widths[0] + widths[1] + widths[2];
		int totalZ = depths[0] + depths[1] + depths[2];
		startX[0] = baseX + (SIZE - totalX) / 2;
		startZ[0] = baseZ + (SIZE - totalZ) / 2;
		for (int i = 1; i < GRID; i++) {
			startX[i] = startX[i - 1] + widths[i - 1];
			startZ[i] = startZ[i - 1] + depths[i - 1];
		}

		int target = MIN_ROOMS + random.nextInt(EXTRA_ROOMS + 1);
		int gx0 = random.nextInt(GRID);
		int gz0 = random.nextInt(GRID);
		addRoom(gx0, gz0, startX, startZ, widths, depths);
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
			Room room = addRoom(pick[2], pick[3], startX, startZ, widths, depths);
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

	/** Three cell sizes that fit in {@link #SIZE} together. */
	private int[] cellSizes() {
		while (true) {
			int[] sizes = new int[GRID];
			int total = 0;
			for (int i = 0; i < GRID; i++) {
				sizes[i] = CELL_SIZES[random.nextInt(CELL_SIZES.length)];
				total += sizes[i];
			}
			if (total <= SIZE) {
				return sizes;
			}
		}
	}

	private Room addRoom(int gx, int gz, int[] startX, int[] startZ, int[] widths, int[] depths) {
		Room room = new Room(gx, gz, startX[gx] + widths[gx] / 2, startZ[gz] + depths[gz] / 2);
		// Rooms are odd-sized and centred in their cell, leaving room for the two walls.
		int maxHalfX = (widths[gx] - 3) / 2;
		int maxHalfZ = (depths[gz] - 3) / 2;
		room.halfX = maxHalfX;
		room.halfZ = maxHalfZ;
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
			// Challenge rooms need space for their vault or course.
			if (room.doors.size() == 1 && room.halfX >= 4 && room.halfZ >= 4) {
				leaves.add(room);
			}
		}
		shuffle(leaves);

		// At least one real puzzle vault when there's room for it, then maybe a couple more challenges.
		List<RoomType> puzzles = new ArrayList<>(List.of(RoomType.DIAL_VAULT, RoomType.RUNE_VAULT));
		shuffle(puzzles);
		List<RoomType> challenges = new ArrayList<>(List.of(puzzles.get(1), RoomType.GAUNTLET, RoomType.LAVA_CROSSING));
		shuffle(challenges);
		challenges.addFirst(puzzles.get(0));
		int count = Math.min(leaves.size(), 1 + random.nextInt(3));
		for (int i = 0; i < count; i++) {
			leaves.get(i).type = challenges.get(i);
		}

		// The biggest well-connected room left over is the main spawner hall.
		Room hall = null;
		for (Room room : rooms) {
			if (room.type == null && (hall == null || room.doors.size() * 100 + room.halfX * room.halfZ > hall.doors.size() * 100 + hall.halfX * hall.halfZ)) {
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

	private void planShapes() {
		for (Room room : rooms) {
			boolean challenge = switch (room.type) {
				case DIAL_VAULT, RUNE_VAULT, GAUNTLET, LAVA_CROSSING -> true;
				default -> false;
			};
			// Shrink some rooms so sizes vary, but keep challenge rooms big enough.
			int minHalf = challenge ? 4 : 2;
			room.halfX = minHalf + random.nextInt(Math.max(1, room.halfX - minHalf + 1));
			room.halfZ = minHalf + random.nextInt(Math.max(1, room.halfZ - minHalf + 1));
			if (room.type == RoomType.SPAWNER_HALL) {
				room.halfX = Math.max(room.halfX, 3);
				room.halfZ = Math.max(room.halfZ, 3);
			}
			int area = (room.halfX * 2 + 1) * (room.halfZ * 2 + 1);
			if (!challenge && room.halfX >= 3 && room.halfZ >= 3) {
				Shape[] shapes = Shape.values();
				room.shape = shapes[random.nextInt(shapes.length)];
				room.cutX = random.nextBoolean() ? 1 : -1;
				room.cutZ = random.nextBoolean() ? 1 : -1;
			}
			if (challenge) {
				room.height = 5 + random.nextInt(2);
			} else if (area <= 35) {
				room.height = 3 + random.nextInt(2);
			} else {
				room.height = 4 + random.nextInt(area > 120 ? 4 : 3);
			}
			if (!challenge && area > 60 && random.nextFloat() < 0.5f) {
				room.dome = 2 + random.nextInt(3);
			}
		}
	}

	/** Gives rooms different floor heights; neighbours differ by at most two blocks. */
	private void planElevations() {
		List<Room> queue = new ArrayList<>();
		Room first = rooms.getFirst();
		first.visited = true;
		queue.add(first);
		while (!queue.isEmpty()) {
			Room room = queue.removeFirst();
			for (Room[] pair : corridors) {
				Room other = pair[0] == room ? pair[1] : pair[1] == room ? pair[0] : null;
				if (other == null || other.visited) {
					continue;
				}
				int[] steps = {-2, 0, 0, 2};
				other.elevation = Math.clamp(room.elevation + steps[random.nextInt(steps.length)], -2, 2);
				other.visited = true;
				queue.add(other);
			}
		}
		for (Room room : rooms) {
			room.floorY = y0 + room.elevation;
		}
		// A loop corridor between rooms four blocks apart in height would be too steep: drop it.
		corridors.removeIf(pair -> {
			if (Math.abs(pair[0].elevation - pair[1].elevation) <= 2) {
				return false;
			}
			pair[0].doors.remove(towards(pair[0], pair[1]));
			pair[1].doors.remove(towards(pair[1], pair[0]));
			return true;
		});
	}

	private static Direction towards(Room a, Room b) {
		return b.gx > a.gx ? Direction.EAST : b.gx < a.gx ? Direction.WEST : b.gz > a.gz ? Direction.SOUTH : Direction.NORTH;
	}

	// ---------------------------------------------------------------- shells

	private void buildShells() {
		for (Room room : rooms) {
			fillWalls(room.minX() - 1, room.floorY, room.minZ() - 1, room.maxX() + 1, room.floorY + room.height + room.dome + 1, room.maxZ() + 1);
		}
		for (Room[] pair : corridors) {
			corridor(pair[0], pair[1], true);
		}
		for (Room room : rooms) {
			carveRoom(room);
		}
		for (Room[] pair : corridors) {
			corridor(pair[0], pair[1], false);
		}
	}

	private void carveRoom(Room room) {
		int pattern = random.nextInt(4);
		for (int dx = -room.halfX; dx <= room.halfX; dx++) {
			for (int dz = -room.halfZ; dz <= room.halfZ; dz++) {
				if (!room.open(dx, dz)) {
					continue;
				}
				int x = room.cx + dx;
				int z = room.cz + dz;
				for (int y = 1; y <= room.ceiling(dx, dz); y++) {
					set(new BlockPos(x, room.floorY + y, z), Blocks.AIR.defaultBlockState());
				}
				// Floor patterns differ from room to room.
				BlockState floor = switch (pattern) {
					case 1 -> (dx + dz & 1) == 0 ? ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState() : ModBlocks.REINFORCED_STONE_BRICKS.defaultBlockState();
					case 2 -> !room.open(dx + 1, dz) || !room.open(dx - 1, dz) || !room.open(dx, dz + 1) || !room.open(dx, dz - 1)
							? ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState() : wall();
					case 3 -> random.nextFloat() < 0.4f ? ModBlocks.MOSSY_REINFORCED_STONE_BRICKS.defaultBlockState() : ModBlocks.REINFORCED_STONE_BRICKS.defaultBlockState();
					default -> wall();
				};
				set(new BlockPos(x, room.floorY, z), floor);
			}
		}
	}

	/**
	 * The shell (walls) or the inside of the corridor between two neighbouring rooms. If the rooms'
	 * floors are at different heights, the corridor floor steps up or down one block at a time.
	 */
	private void corridor(Room a, Room b, boolean shell) {
		if (a.gx > b.gx || a.gz > b.gz) {
			Room swap = a;
			a = b;
			b = swap;
		}
		boolean alongX = a.gx != b.gx;
		int start = alongX ? a.maxX() + 1 : a.maxZ() + 1;
		int end = alongX ? b.minX() - 1 : b.minZ() - 1;
		int length = end - start + 1;
		int centre = alongX ? a.cz : a.cx;
		int diff = b.floorY - a.floorY;
		int low = Math.min(a.floorY, b.floorY);
		int high = Math.max(a.floorY, b.floorY);
		boolean web = !shell && random.nextFloat() < 0.3f;
		int webAt = random.nextInt(length);
		for (int i = 0; i < length; i++) {
			int floorY = a.floorY + Math.floorDiv(diff * (i + 1), length + 1);
			int along = start + i;
			if (shell) {
				for (int side = -2; side <= 2; side++) {
					for (int y = low; y <= high + 4; y++) {
						set(alongX ? new BlockPos(along, y, centre + side) : new BlockPos(centre + side, y, along), wall());
					}
				}
				continue;
			}
			for (int side = -1; side <= 1; side++) {
				set(alongX ? new BlockPos(along, floorY, centre + side) : new BlockPos(centre + side, floorY, along), wall());
				for (int y = floorY + 1; y <= floorY + 3; y++) {
					set(alongX ? new BlockPos(along, y, centre + side) : new BlockPos(centre + side, y, along), Blocks.AIR.defaultBlockState());
				}
			}
			if (web && i == webAt) {
				int side = random.nextInt(3) - 1;
				set(alongX ? new BlockPos(along, floorY + 3, centre + side) : new BlockPos(centre + side, floorY + 3, along), Blocks.COBWEB.defaultBlockState());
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
			boolean alongX = a.gx != b.gx;
			int start = alongX ? a.maxX() + 1 : a.maxZ() + 1;
			int end = alongX ? b.minX() - 1 : b.minZ() - 1;
			int length = end - start + 1;
			// Only on the flat middle part, never on a step or in a doorway.
			for (int attempt = 0; attempt < 6; attempt++) {
				int i = 1 + random.nextInt(Math.max(1, length - 2));
				if (i >= length - 1) {
					continue;
				}
				int diff = b.floorY - a.floorY;
				int floorY = a.floorY + Math.floorDiv(diff * (i + 1), length + 1);
				int before = a.floorY + Math.floorDiv(diff * i, length + 1);
				int after = a.floorY + Math.floorDiv(diff * (i + 2), length + 1);
				if (before != floorY || after != floorY) {
					continue;
				}
				int centre = alongX ? a.cz : a.cx;
				BlockPos at = alongX ? new BlockPos(start + i, floorY, centre) : new BlockPos(centre, floorY, start + i);
				trap(at, randomTrap());
				break;
			}
		}
	}

	private TrapType randomTrap() {
		TrapType[] types = TrapType.values();
		return types[random.nextInt(types.length)];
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

	private BlockPos floor(Room room, int x, int z) {
		return new BlockPos(x, room.floorY + 1, z);
	}

	private void spawnerHall(Room room) {
		EntityType<?>[] mobs = {EntityTypes.ZOMBIE, EntityTypes.ZOMBIE, EntityTypes.SKELETON, EntityTypes.SPIDER};
		BlockPos center = floor(room, room.cx, room.cz);
		boolean raised = random.nextBoolean();
		if (raised) {
			// The spawner sits on a dais in the middle.
			set(center, ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState());
			center = center.above();
		}
		spawner(center, mobs[random.nextInt(mobs.length)]);
		if (random.nextBoolean() && room.halfX >= 3 && room.halfZ >= 3) {
			// A second spawner of a different kind off to one side.
			BlockPos spot = randomFree(room);
			if (spot != null) {
				spawner(spot, mobs[random.nextInt(mobs.length)]);
			}
		}
		if (room.halfX >= 3 && room.halfZ >= 3) {
			int a = 2 + random.nextInt(Math.max(1, room.halfX - 2));
			int b = 2 + random.nextInt(Math.max(1, room.halfZ - 2));
			for (int sx = -1; sx <= 1; sx += 2) {
				for (int sz = -1; sz <= 1; sz += 2) {
					pillar(room, room.cx + sx * a, room.cz + sz * b, ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState());
				}
			}
		}
		chestsByWalls(room, 2, ROOM_LOOT);
		cobwebs(room, 3 + random.nextInt(5));
		roomTraps(room, 1 + random.nextInt(2));
	}

	private void crypt(Room room) {
		boolean alongX = random.nextBoolean();
		List<BlockPos> tombs = new ArrayList<>();
		int offU = random.nextInt(2);
		int offV = random.nextInt(3);
		for (int x = room.minX() + offU; x <= room.maxX(); x += alongX ? 3 : 2) {
			for (int z = room.minZ() + offV; z <= room.maxZ(); z += alongX ? 2 : 3) {
				BlockPos first = floor(room, x, z);
				BlockPos second = alongX ? first.east() : first.south();
				if (free(room, first) && free(room, second)) {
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
				BlockPos pos = floor(room, x, z);
				// Leave every other shelf gap so hint tablets can still be found in some walls.
				if (!againstWall(room, x, z) || !free(room, pos) || random.nextFloat() < 0.25f) {
					continue;
				}
				int height = random.nextFloat() < 0.15f ? 1 + random.nextInt(top) : top;
				for (int y = 0; y < height; y++) {
					set(pos.above(y), Blocks.BOOKSHELF.defaultBlockState());
				}
			}
		}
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
		roomTraps(room, 3 + random.nextInt(4));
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
		int cornerX = random.nextBoolean() ? room.minX() : room.maxX();
		int cornerZ = random.nextBoolean() ? room.minZ() : room.maxZ();
		int reach = 2 + random.nextInt(2);
		for (int x = room.minX(); x <= room.maxX(); x++) {
			for (int z = room.minZ(); z <= room.maxZ(); z++) {
				int distance = Math.abs(x - cornerX) + Math.abs(z - cornerZ);
				int height = room.height - distance * room.height / (reach + 1);
				BlockPos pos = floor(room, x, z);
				if (height <= 0 || !free(room, pos)) {
					continue;
				}
				for (int y = 0; y < height; y++) {
					set(pos.above(y), rubble[random.nextInt(rubble.length)]);
				}
			}
		}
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
		roomTraps(room, random.nextInt(2));
	}

	private void spiderNest(Room room) {
		for (int dx = -room.halfX; dx <= room.halfX; dx++) {
			for (int dz = -room.halfZ; dz <= room.halfZ; dz++) {
				if (!room.open(dx, dz)) {
					continue;
				}
				int x = room.cx + dx;
				int z = room.cz + dz;
				int top = room.ceiling(dx, dz);
				for (int y = 1; y <= top; y++) {
					BlockPos pos = new BlockPos(x, room.floorY + y, z);
					float chance = 0.08f + 0.1f * y / top + (againstWall(room, x, z) ? 0.12f : 0f);
					if (!free(room, floor(room, x, z))) {
						chance *= y > 2 ? 0.6f : 0.15f;
					}
					if (random.nextFloat() < chance && level.getBlockState(pos).isAir()) {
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

	/** Hidden traps on open floor, often in the walkways. */
	private void roomTraps(Room room, int count) {
		for (int i = 0; i < count; i++) {
			for (int attempt = 0; attempt < 10; attempt++) {
				int dx = random.nextInt(room.halfX * 2 + 1) - room.halfX;
				int dz = random.nextInt(room.halfZ * 2 + 1) - room.halfZ;
				BlockPos above = floor(room, room.cx + dx, room.cz + dz);
				BlockState under = level.getBlockState(above.below());
				boolean plainFloor = under.is(ModBlocks.REINFORCED_STONE_BRICKS) || under.is(ModBlocks.MOSSY_REINFORCED_STONE_BRICKS)
						|| under.is(ModBlocks.CHISELED_REINFORCED_STONE);
				if (room.open(dx, dz) && (dx != 0 || dz != 0) && level.getBlockState(above).isAir() && plainFloor) {
					trap(above.below(), randomTrap());
					break;
				}
			}
		}
	}

	// ---------------------------------------------------------------- challenge rooms

	private void dialVault(Room room) {
		Direction back = room.doors.iterator().next().getOpposite();
		alcove(room, back);
		vaultDressing(room, back);

		// Four dials set into the walls round the room, each with its key hidden in the wall under it
		// and a marker block above it that matches its hint tablet elsewhere.
		Direction left = back.getCounterClockWise();
		Direction right = back.getClockWise();
		List<WallSlot> slots = wallSlots(room);
		slots.removeIf(slot -> nearAlcove(room, back, slot.pos()));
		shuffle(slots);
		List<WallSlot> chosen = new ArrayList<>();
		// One on each side wall, one of them near the back so the vault falls between the dials.
		pickSlot(slots, chosen, slot -> slot.outward() == left && depthOf(room, back, slot.pos()) <= 3);
		pickSlot(slots, chosen, slot -> slot.outward() == right);
		while (chosen.size() < 4 && pickSlot(slots, chosen, slot -> true)) {
		}
		int[] solution = new int[chosen.size()];
		List<BlockPos> dials = new ArrayList<>();
		for (int i = 0; i < chosen.size(); i++) {
			solution[i] = 1 + random.nextInt(RuneDialBlock.GLYPHS - 1);
			BlockPos dial = chosen.get(i).pos();
			set(dial, ModBlocks.RUNE_DIAL.defaultBlockState());
			set(dial.below(), ModBlocks.RUNE_KEY.defaultBlockState().setValue(RuneDialBlock.GLYPH, solution[i]));
			set(dial.above(), MARKERS[i].defaultBlockState());
			dials.add(dial);
		}
		dialSets.add(dials);
		pendingHints.add(new Object[] {room, solution});
	}

	private boolean pickSlot(List<WallSlot> slots, List<WallSlot> chosen, java.util.function.Predicate<WallSlot> want) {
		for (WallSlot slot : slots) {
			if (!want.test(slot)) {
				continue;
			}
			boolean spaced = true;
			for (WallSlot other : chosen) {
				if (other.pos().distManhattan(slot.pos()) < 3) {
					spaced = false;
				}
			}
			if (spaced) {
				chosen.add(slot);
				slots.remove(slot);
				return true;
			}
		}
		return false;
	}

	private boolean nearAlcove(Room room, Direction back, BlockPos pos) {
		int depth = depthOf(room, back, pos);
		int along = alongOf(room, back, pos);
		return depth <= 3 && Math.abs(along) <= 3;
	}

	/** How far {@code pos} is from the {@code back} wall into the room (0 is against it). */
	private int depthOf(Room room, Direction back, BlockPos pos) {
		BlockPos origin = at(room, back, 0, 0, 0);
		Direction in = back.getOpposite();
		return (pos.getX() - origin.getX()) * in.getStepX() + (pos.getZ() - origin.getZ()) * in.getStepZ();
	}

	private int alongOf(Room room, Direction back, BlockPos pos) {
		BlockPos origin = at(room, back, 0, 0, 0);
		Direction along = back.getClockWise();
		return (pos.getX() - origin.getX()) * along.getStepX() + (pos.getZ() - origin.getZ()) * along.getStepZ();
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
		Set<BlockPos> all = new HashSet<>();
		for (BlockPos[] row : tiles) {
			all.addAll(List.of(row));
		}
		while (dark.isEmpty()) {
			presses.clear();
			for (BlockPos tile : all) {
				if (random.nextFloat() < 0.4f) {
					presses.add(tile);
				}
			}
			for (BlockPos press : presses) {
				for (BlockPos flipped : RuneTileBlock.affected(press)) {
					if (all.contains(flipped) && !dark.remove(flipped)) {
						dark.add(flipped);
					}
				}
			}
		}
		for (BlockPos tile : all) {
			set(tile, ModBlocks.RUNE_TILE.defaultBlockState().setValue(RuneTileBlock.LIT, !dark.contains(tile)));
		}
		runeSolutions.add(new ArrayList<>(presses));
		vaultDressing(room, back);
		// Wrong steps around the grid are trapped.
		roomTraps(room, 1 + random.nextInt(2));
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
				TrapType type = roll < 0.45f ? TrapType.PIT : roll < 0.6f ? TrapType.ARROWS : roll < 0.7f ? TrapType.FLAME
						: roll < 0.8f ? TrapType.POISON : roll < 0.9f ? TrapType.CRUSH : TrapType.BLAST;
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
		int u = 0;
		for (int v = depth - 3; v >= 2; v -= 2) {
			u = Math.clamp(u + random.nextInt(3) - 1, -half, half);
			set(at(room, back, u, v, -1), wall());
			set(at(room, back, u, v, 0), ModBlocks.CHISELED_REINFORCED_STONE.defaultBlockState());
		}
		for (int i = 0; i < 2; i++) {
			int du = random.nextInt(half * 2 + 1) - half;
			int dv = 2 + random.nextInt(Math.max(1, depth - 4));
			set(at(room, back, du, dv, 0), ModBlocks.REINFORCED_STONE_BRICKS.defaultBlockState());
		}
		Direction in = back.getOpposite();
		chest(at(room, back, 0, 0, 1), in, VAULT_LOOT);
	}

	// ---------------------------------------------------------------- hints

	/** Hangs each dial's hint tablet, under its marker, in a different room where possible. */
	private void placeHints() {
		for (Object[] entry : pendingHints) {
			Room vault = (Room) entry[0];
			int[] solution = (int[]) entry[1];
			List<Room> hosts = new ArrayList<>();
			for (Room room : rooms) {
				if (room != vault) {
					hosts.add(room);
				}
			}
			shuffle(hosts);
			List<BlockPos> tablets = new ArrayList<>();
			for (int i = 0; i < solution.length; i++) {
				WallSlot slot = null;
				// Go round the other rooms in turn so the tablets end up spread out.
				for (int tries = 0; tries < hosts.size() && slot == null; tries++) {
					Room host = hosts.get((i + tries) % hosts.size());
					List<WallSlot> slots = wallSlots(host);
					if (!slots.isEmpty()) {
						slot = slots.get(random.nextInt(slots.size()));
					}
				}
				if (slot == null) {
					List<WallSlot> slots = wallSlots(vault);
					slots.removeIf(s -> nearAlcove(vault, vault.doors.iterator().next().getOpposite(), s.pos()));
					if (slots.isEmpty()) {
						continue;
					}
					slot = slots.get(random.nextInt(slots.size()));
				}
				set(slot.pos(), ModBlocks.RUNE_TABLET.defaultBlockState().setValue(RuneDialBlock.GLYPH, solution[i]));
				set(slot.pos().above(), MARKERS[i].defaultBlockState());
				tablets.add(slot.pos());
			}
			hintTablets.add(tablets);
		}
	}

	/**
	 * Spots in a room's walls at eye height (two above the floor) with solid wall above and below and
	 * open floor in front, where a dial or tablet can go.
	 */
	private List<WallSlot> wallSlots(Room room) {
		List<WallSlot> slots = new ArrayList<>();
		for (int dx = -room.halfX; dx <= room.halfX; dx++) {
			for (int dz = -room.halfZ; dz <= room.halfZ; dz++) {
				if (!room.open(dx, dz)) {
					continue;
				}
				BlockPos front = new BlockPos(room.cx + dx, room.floorY + 2, room.cz + dz);
				if (!level.getBlockState(front).isAir() || !level.getBlockState(front.below()).isAir()) {
					continue;
				}
				for (Direction direction : Direction.Plane.HORIZONTAL) {
					if (room.open(dx + direction.getStepX(), dz + direction.getStepZ())) {
						continue;
					}
					BlockPos spot = front.relative(direction);
					if (isWall(spot) && isWall(spot.below()) && isWall(spot.above())) {
						slots.add(new WallSlot(spot, direction));
					}
				}
			}
		}
		return slots;
	}

	private boolean isWall(BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		return state.is(ModBlocks.REINFORCED_STONE_BRICKS) || state.is(ModBlocks.MOSSY_REINFORCED_STONE_BRICKS);
	}

	// ---------------------------------------------------------------- traps

	private void trap(BlockPos floor, TrapType type) {
		set(floor, ModBlocks.TRAP_FLOOR.defaultBlockState().setValue(TrapFloorBlock.TRAP, type));
		if (type == TrapType.PIT) {
			pits.add(floor);
		}
	}

	/** Digs a lined shaft under every pit trap, with lava at the bottom and no way back up. */
	private void digPits() {
		Set<BlockPos> pitSet = new HashSet<>(pits);
		for (BlockPos pit : pits) {
			for (BlockPos pos : BlockPos.betweenClosed(pit.offset(-1, -PIT_DEPTH - 2, -1), pit.offset(1, -1, 1))) {
				BlockPos column = new BlockPos(pos.getX(), pit.getY(), pos.getZ());
				if (!pitSet.contains(column) && !level.getBlockState(pos).is(Blocks.LAVA)) {
					set(pos.immutable(), wall());
				}
			}
		}
		for (BlockPos pit : pits) {
			for (int y = 1; y <= PIT_DEPTH; y++) {
				set(pit.below(y), Blocks.AIR.defaultBlockState());
			}
			set(pit.below(PIT_DEPTH + 1), Blocks.LAVA.defaultBlockState());
		}
	}

	// ---------------------------------------------------------------- helpers

	/**
	 * A position in a box-shaped room, measured from one of its walls: {@code back} is the wall,
	 * {@code u} runs along it (0 is the middle), {@code v} is how far into the room (0 is right against
	 * the wall, -1 is the wall itself), and {@code y} is height above the floor (0 is the floor block).
	 */
	private BlockPos at(Room room, Direction back, int u, int v, int y) {
		Direction in = back.getOpposite();
		Direction along = back.getClockWise();
		int depthHalf = back.getAxis() == Direction.Axis.X ? room.halfX : room.halfZ;
		int x = room.cx + back.getStepX() * depthHalf + in.getStepX() * v + along.getStepX() * u;
		int z = room.cz + back.getStepZ() * depthHalf + in.getStepZ() * v + along.getStepZ() * u;
		return new BlockPos(x, room.floorY + y, z);
	}

	private static int depth(Room room, Direction back) {
		return (back.getAxis() == Direction.Axis.X ? room.halfX : room.halfZ) * 2 + 1;
	}

	private static long key(int u, int v) {
		return ((long) u << 32) ^ (v & 0xffffffffL);
	}

	/** Whether a spot one above the floor is open, empty and off the walkways that join the doors. */
	private boolean free(Room room, BlockPos pos) {
		int dx = pos.getX() - room.cx;
		int dz = pos.getZ() - room.cz;
		if (!room.open(dx, dz)) {
			return false;
		}
		for (Direction door : room.doors) {
			if (door.getAxis() == Direction.Axis.X && Math.abs(dz) <= 1 && Integer.signum(dx) != -door.getStepX()) {
				return false;
			}
			if (door.getAxis() == Direction.Axis.Z && Math.abs(dx) <= 1 && Integer.signum(dz) != -door.getStepZ()) {
				return false;
			}
		}
		return level.getBlockState(pos).isAir();
	}

	/** Whether an open floor cell is up against a wall (of the room or of its shape). */
	private static boolean againstWall(Room room, int x, int z) {
		int dx = x - room.cx;
		int dz = z - room.cz;
		return !room.open(dx + 1, dz) || !room.open(dx - 1, dz) || !room.open(dx, dz + 1) || !room.open(dx, dz - 1);
	}

	/** The direction from an open floor cell to a wall next to it, if any. */
	private static Direction wallSide(Room room, int x, int z) {
		int dx = x - room.cx;
		int dz = z - room.cz;
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			if (!room.open(dx + direction.getStepX(), dz + direction.getStepZ())) {
				return direction;
			}
		}
		return null;
	}

	private BlockPos randomFree(Room room) {
		for (int attempt = 0; attempt < 40; attempt++) {
			BlockPos pos = floor(room, room.minX() + random.nextInt(room.halfX * 2 + 1), room.minZ() + random.nextInt(room.halfZ * 2 + 1));
			if (free(room, pos)) {
				return pos;
			}
		}
		return null;
	}

	private void chestsByWalls(Room room, int count, ResourceKey<LootTable> loot) {
		int placed = 0;
		for (int attempt = 0; attempt < 60 && placed < count; attempt++) {
			BlockPos pos = floor(room, room.minX() + random.nextInt(room.halfX * 2 + 1), room.minZ() + random.nextInt(room.halfZ * 2 + 1));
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
				int top = room.ceiling(floor.getX() - room.cx, floor.getZ() - room.cz);
				int y = random.nextFloat() < 0.6f ? top : 1 + random.nextInt(top);
				BlockPos pos = new BlockPos(floor.getX(), room.floorY + y, floor.getZ());
				if (level.getBlockState(pos).isAir()) {
					set(pos, Blocks.COBWEB.defaultBlockState());
				}
			}
		}
	}

	private void pillar(Room room, int x, int z, BlockState state) {
		BlockPos base = floor(room, x, z);
		if (!free(room, base)) {
			return;
		}
		int top = room.ceiling(x - room.cx, z - room.cz);
		for (int y = 1; y <= top; y++) {
			set(new BlockPos(x, room.floorY + y, z), state);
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
					set(new BlockPos(x, y, z), wall());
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
