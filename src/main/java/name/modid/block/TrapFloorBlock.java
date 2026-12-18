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
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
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
	private static final int REARM_TICKS = 60;
	private static final int FIRE_SECONDS = 5;
	private static final int POISON_TICKS = 8 * 20;
	private static final int SILVERFISH = 3;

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
			case PIT -> {
				level.playSound(null, pos, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 1.0f, 0.6f);
				level.sendParticles(ParticleTypes.LARGE_SMOKE, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 12, 0.3, 0.1, 0.3, 0.02);
				level.removeBlock(pos, false);
				return;
			}
		}
		level.setBlock(pos, state.setValue(ARMED, false), Block.UPDATE_ALL);
		level.scheduleTick(pos, state.getBlock(), REARM_TICKS);
	}

	/** Fires an arrow out of the nearest wall on two or more sides, aimed at the victim. */
	private static void arrows(ServerLevel level, BlockPos pos, LivingEntity victim) {
		Vec3 target = victim.position().add(0, victim.getBbHeight() * 0.6, 0);
		BlockPos head = BlockPos.containing(target);
		int fired = 0;
		for (Direction direction : Direction.Plane.HORIZONTAL) {
			// Walk out to the first solid block, then fire from just in front of it.
			BlockPos at = head;
			int distance = 0;
			while (distance < 7 && level.getBlockState(at.relative(direction)).isAir()) {
				at = at.relative(direction);
				distance++;
			}
			if (distance < 2 || distance >= 7) {
				continue;
			}
			var arrow = EntityTypes.ARROW.create(level, EntitySpawnReason.TRIGGERED);
			if (arrow == null) {
				continue;
			}
			Vec3 from = Vec3.atCenterOf(at).add(direction.getStepX() * 0.4, 0, direction.getStepZ() * 0.4);
			arrow.snapTo(from.x, target.y, from.z);
			arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
			arrow.shoot(target.x - from.x, 0.05, target.z - from.z, 1.8f, 2.0f);
			level.addFreshEntity(arrow);
			fired++;
		}
		if (fired > 0) {
			level.playSound(null, pos, SoundEvents.ARROW_SHOOT, SoundSource.BLOCKS, 1.0f, 0.8f);
		}
	}

	private static void flame(ServerLevel level, BlockPos pos, LivingEntity victim) {
		victim.igniteForSeconds(FIRE_SECONDS);
		level.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5, pos.getY() + 1.2, pos.getZ() + 0.5, 40, 0.4, 0.6, 0.4, 0.05);
		level.playSound(null, pos, SoundEvents.FIRECHARGE_USE, SoundSource.BLOCKS, 1.0f, 1.0f);
	}

	private static void poison(ServerLevel level, BlockPos pos) {
		AABB cloud = new AABB(pos.above()).inflate(2.5, 1.5, 2.5);
		List<LivingEntity> caught = level.getEntitiesOfClass(LivingEntity.class, cloud);
		for (LivingEntity entity : caught) {
			entity.addEffect(new MobEffectInstance(MobEffects.POISON, POISON_TICKS, 1));
		}
		level.sendParticles(ParticleTypes.SNEEZE, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 60, 1.5, 0.8, 1.5, 0.01);
		level.playSound(null, pos, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0f, 0.5f);
	}

	private static void ambush(ServerLevel level, BlockPos pos) {
		for (int i = 0; i < SILVERFISH; i++) {
			var silverfish = EntityTypes.SILVERFISH.create(level, EntitySpawnReason.TRIGGERED);
			if (silverfish == null) {
				continue;
			}
			double dx = (level.getRandom().nextDouble() - 0.5) * 2.0;
			double dz = (level.getRandom().nextDouble() - 0.5) * 2.0;
			silverfish.snapTo(pos.getX() + 0.5 + dx, pos.getY() + 1.0, pos.getZ() + 0.5 + dz);
			level.addFreshEntity(silverfish);
		}
		level.sendParticles(ParticleTypes.POOF, pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5, 20, 0.8, 0.2, 0.8, 0.02);
		level.playSound(null, pos, SoundEvents.SILVERFISH_AMBIENT, SoundSource.HOSTILE, 1.0f, 0.8f);
	}
}
