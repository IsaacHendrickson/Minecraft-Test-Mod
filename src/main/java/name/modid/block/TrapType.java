package name.modid.block;

import net.minecraft.util.StringRepresentable;

/** What a {@link TrapFloorBlock} does when a player steps on it. */
public enum TrapType implements StringRepresentable {
	/** Arrows fly out of the walls at you. */
	ARROWS("arrows"),
	/** A burst of flame sets you alight. */
	FLAME("flame"),
	/** A cloud of poison gas hurts everything nearby. */
	POISON("poison"),
	/** Silverfish pour out of the cracks. */
	AMBUSH("ambush"),
	/** The tile gives way and drops you into a pit. Only works once. */
	PIT("pit");

	private final String name;

	TrapType(String name) {
		this.name = name;
	}

	@Override
	public String getSerializedName() {
		return this.name;
	}
}
