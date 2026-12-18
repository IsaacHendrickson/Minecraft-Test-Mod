package name.modid.block;

import net.minecraft.util.StringRepresentable;

/** What a {@link TrapFloorBlock} does when a player steps on it. */
public enum TrapType implements StringRepresentable {
	/** Volleys of flaming arrows fly out of the walls at you. */
	ARROWS("arrows"),
	/** A blast of flame burns you and sets you alight for a long time. */
	FLAME("flame"),
	/** A cloud of poison and wither gas hurts everything nearby. */
	POISON("poison"),
	/** Cave spiders and silverfish pour out of the cracks. */
	AMBUSH("ambush"),
	/** The tile gives way and drops you down a deep pit into lava. Only works once. */
	PIT("pit"),
	/** Anvils drop from the ceiling onto you. */
	CRUSH("crush"),
	/** A hidden charge explodes under you. It hurts but doesn't break the dungeon. */
	BLAST("blast");

	private final String name;

	TrapType(String name) {
		this.name = name;
	}

	@Override
	public String getSerializedName() {
		return this.name;
	}
}
