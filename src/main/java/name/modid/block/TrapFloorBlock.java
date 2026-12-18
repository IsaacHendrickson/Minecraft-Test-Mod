package name.modid.block;

import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A floor tile that springs a trap when a player (not in creative or spectator) steps on it. It looks
 * nearly like reinforced stone, but has a faint seam around the edge if you look closely.
 * After going off it re-arms itself a few seconds later, except for {@link TrapType#PIT}.
 */
public class TrapFloorBlock extends Block {
	// ----- Numbers you can tweak -----
	/** Ticks before a trap can go off again (20 ticks = 1 second). */
	private static final int REARM_TICKS = 50;
	/** Arrows fired from each wall per volley, and damage per arrow before speed is counted. */
	private static final int ARROWS_PER_WALL = 3;
	private static final double ARROW_DAMAGE = 5.0;
	private static final int FLAME_DAMAGE = 8;
	private static final int FIRE_SECONDS = 12;
	private static final int POISON_TICKS = 15 * 20;
	private static final int WITHER_TICKS = 8 * 20;
	private static final int CAVE_SPIDERS = 3;
	private static final int SILVERFISH = 4;
	private static final int ANVILS = 3;
	private static final float BLAST_POWER = 3.5f;

	public static final EnumProperty<TrapType> TRAP = EnumProperty.create("trap", TrapType.class);
	public static final BooleanProperty ARMED = BooleanProperty.create("armed");

	public TrapFloorBlock(Properties properties) {
		super(properties);
		registerDefaultState(defaultBlockState().setValue(TRAP, TrapType.ARROWS).setValue(ARMED, true));
	}

	@Override
	protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
		builder.add(TRAP, ARMED);
	}

	@Override
	public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
		if (level instanceof ServerLevel serverLevel && state.getValue(ARMED)
				&& entity instanceof Player player && !player.isCreative() && !player.isSpectator()) {
			spring(serverLevel, pos, state, player);
		}
		super.stepOn(level, pos, state, entity);
	}

	@Override
	protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		if (!state.getValue(ARMED)) {
			level.setBlock(pos, state.setValue(ARMED, true), Block.UPDATE_ALL);
		}
	}

	/** Sets the trap off on {@code victim}. */
	public static void spring(ServerLevel level, BlockPos pos, BlockState state, LivingEntity victim) {
		TrapType type = state.getValue(TRAP);
		level.playSound(null, pos, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 1.0f, 0.5f);
		switch (type) {
			case ARROWS -> arrows(level, pos, victim);
			case FLAME -> flame(level, pos, victim);
			case POISON -> poison(level, pos);
			case AMBUSH -> ambush(level, pos);
			case CRUSH -> crush(level, victim);
			case BLAST -> blast(level, pos);
			case PIT -> {
				level.playSound(null, pos, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 1.0f, 0.6f);
				level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 12, 0.3, 0.1, 0.3, 0.02);
				level.removeBlock(pos, false);
				return;
			}
		}
		if (level.getBlockState(pos).is(state.getBlock())) {
			level.setBlock(pos, state.setValue(ARMED, false), Block.UPDATE_ALL);
			level.scheduleTick(pos, state.getBlock(), REARM_TICKS);
		}
	}

	/** Fires a volley of burning arrows out of the nearest wall on every side, aimed at the victim. */
	private static void arrows(ServerLevel level, BlockPos pos, LivingEntity victim) {
		Vec3 target = victim.position().add(0, victim.getBbHeight() * 0.6, 0);
		BlockPos head = BlockPos.containing(target);
		int fired = 0;
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			// Walk out to the first solid block, then fire from just in front of it.
			BlockPos at = head;
			int distance = 0;
			while (distance < 9 && level.getBlockState(at.relative(direction)).isAir()) {
				at = at.relative(direction);
				distance++;
			}
			if (distance < 1 || distance >= 9) {
				continue;
			}
			for (int i = 0; i < ARROWS_PER_WALL; i++) {
				var arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.TRIGGERED);
				if (arrow == null) {
					continue;
				}
				Vec3 from = Vec3.atCenterOf(at).add(direction.getStepX() * 0.4, 0, direction.getStepZ() * 0.4);
				arrow.snapTo(from.x, target.y - 0.3 + i * 0.3, from.z);
				arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
				arrow.setBaseDamage(ARROW_DAMAGE);
				arrow.igniteForSeconds(5);
				arrow.shoot(target.x - from.x, 0.03, target.z - from.z, 2.2f, 1.5f);
				level.addFreshEntity(arrow);
				fired++;
			}
		}
		if (fired > 0) {
			level.playSound(null, pos, SoundEvents.ARROW_SHOOT, SoundSource.BLOCKS, 1.5f, 0.7f);
		}
	}

	private static void flame(ServerLevel level, BlockPos pos, LivingEntity victim) {
		victim.hurtServer(level, level.damageSources().inFire(), FLAME_DAMAGE);
		victim.igniteForSeconds(FIRE_SECONDS);
		level.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 80, 0.6, 1.0, 0.6, 0.08);
		level.sendParticles(ParticleTypes.LAVA, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 10, 0.4, 0.2, 0.4, 0.0);
		level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 1.5f, 0.7f);
	}

	private static void poison(ServerLevel level, BlockPos pos) {
		AABB cloud = new AABB(pos.above()).inflate(3.5, 2.0, 3.5);
		List<LivingEntity> caught = level.getEntitiesOfClass(LivingEntity.class, cloud);
		for (LivingEntity entity : caught) {
			entity.addEffect(new MobEffectInstance(MobEffects.POISON, POISON_TICKS, 2));
			entity.addEffect(new MobEffectInstance(MobEffects.WITHER, WITHER_TICKS, 1));
			entity.addEffect(new MobEffectInstance(MobEffects.SLOWNESS, POISON_TICKS, 1));
		}
		level.sendParticles(ParticleTypes.SNEEZE, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 120, 2.5, 1.2, 2.5, 0.01);
		level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 40, 2.0, 1.0, 2.0, 0.01);
		level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.5f, 0.4f);
	}

	private static void ambush(ServerLevel level, BlockPos pos) {
		spawnAround(level, pos, EntityTypes.CAVE_SPIDER, CAVE_SPIDERS);
		spawnAround(level, pos, EntityTypes.SILVERFISH, SILVERFISH);
		level.sendParticles(ParticleTypes.POOF, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 30, 1.2, 0.2, 1.2, 0.02);
		level.playSound(null, pos, SoundEvents.SILVERFISH_AMBIENT, SoundSource.HOSTILE, 1.5f, 0.8f);
	}

	private static void spawnAround(ServerLevel level, BlockPos pos, EntityType<?> type, int count) {
		for (int i = 0; i < count; i++) {
			Entity mob = type.create(level, EntitySpawnReason.TRIGGERED);
			if (mob == null) {
				continue;
			}
			double dx = (level.getRandom().nextDouble() - 0.5) * 3.0;
			double dz = (level.getRandom().nextDouble() - 0.5) * 3.0;
			mob.snapTo(pos.getX() + 0.5 + dx, pos.getY() + 1.0, pos.getZ() + 0.5 + dz);
			level.addFreshEntity(mob);
		}
	}

	/** Drops anvils from just under the ceiling, on and around the victim. */
	private static void crush(ServerLevel level, LivingEntity victim) {
		BlockPos feet = victim.blockPosition();
		for (int i = 0; i < ANVILS; i++) {
			BlockPos column = i == 0 ? feet : feet.offset(level.getRandom().nextInt(3) - 1, 0, level.getRandom().nextInt(3) - 1);
			// Find the highest open block above the victim, up to 8 up.
			BlockPos top = column;
			for (int y = 1; y <= 8 && level.getBlockState(column.above(y)).isAir(); y++) {
				top = column.above(y);
			}
			if (top.getY() - feet.getY() < 2) {
				continue;
			}
			FallingBlockEntity anvil = FallingBlockEntity.fall(level, top, Blocks.ANVIL.defaultBlockState());
			anvil.setHurtsEntities(4.0f, 40);
			anvil.disableDrop();
		}
		level.playSound(null, feet, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.8f, 0.5f);
	}

	private static void blast(ServerLevel level, BlockPos pos) {
		// NONE: hurts and throws whoever is nearby without breaking any blocks.
		level.explode(null, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, BLAST_POWER, Level.ExplosionInteraction.NONE);
	}
}
