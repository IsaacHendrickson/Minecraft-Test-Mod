package name.modid.client.entity;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;

import name.modid.entity.SandWurm;

/** A head with four fangs, followed by body segments that each hang off the one in front. */
public class SandWurmModel extends EntityModel<SandWurmRenderState> {
	/** Nose to tail, in model pixels (16 to a block). */
	private static final float BODY_LENGTH = 48.0f;
	/** Nose-down angle as it hits the sand at the end of a leap, in radians. */
	private static final float LANDING_ANGLE = 0.9f;
	/** How steeply it dives, in radians. */
	private static final float DIVE_ANGLE = 1.2f;
	/** How steeply the neck comes up out of the sand while eating, in radians. */
	private static final float NECK_ANGLE = -1.3f;

	private final ModelPart body;
	private final ModelPart head;
	private final ModelPart[] segments = new ModelPart[4];
	private final ModelPart[] fangs = new ModelPart[4];

	public SandWurmModel(ModelPart root) {
		super(root);
		this.body = root.getChild("body");
		this.head = this.body.getChild("head");

		for (int i = 0; i < this.fangs.length; i++) {
			this.fangs[i] = this.head.getChild("fang" + i);
		}

		ModelPart parent = this.body;

		for (int i = 0; i < this.segments.length; i++) {
			this.segments[i] = parent.getChild("segment" + i);
			parent = this.segments[i];
		}
	}

	public static LayerDefinition createLayer() {
		MeshDefinition mesh = new MeshDefinition();
		// y = 24 is the ground in model space, and smaller numbers are higher up.
		PartDefinition body = mesh.getRoot().addOrReplaceChild("body", CubeListBuilder.create(), PartPose.offset(0, 16, 0));

		PartDefinition head = body.addOrReplaceChild("head",
				CubeListBuilder.create().texOffs(0, 0).addBox(-8, -8, -10, 16, 16, 10),
				PartPose.offset(0, 0, -10));

		int[][] corners = {{-6, -6}, {4, -6}, {-6, 4}, {4, 4}};

		for (int i = 0; i < corners.length; i++) {
			head.addOrReplaceChild("fang" + i,
					CubeListBuilder.create().texOffs(28, 50).addBox(-1, -1, -4, 2, 2, 4),
					PartPose.offset(corners[i][0] + 1, corners[i][1] + 1, -10));
		}

		PartDefinition segment0 = segment(body, "segment0", 52, 0, 14, 10, PartPose.offset(0, 0, -10));
		PartDefinition segment1 = segment(segment0, "segment1", 0, 26, 12, 10, PartPose.offset(0, 0, 10));
		PartDefinition segment2 = segment(segment1, "segment2", 44, 26, 10, 9, PartPose.offset(0, 0, 10));
		segment(segment2, "segment3", 82, 26, 6, 9, PartPose.offset(0, 0, 9));

		return LayerDefinition.create(mesh, 128, 64);
	}

	private static PartDefinition segment(PartDefinition parent, String name, int u, int v, int size, int length, PartPose pose) {
		PartDefinition part = parent.addOrReplaceChild(name,
				CubeListBuilder.create().texOffs(u, v).addBox(-size / 2.0f, -size / 2.0f, 0, size, size, length),
				pose);
		// A raised scale plate along its back.
		part.addOrReplaceChild("plate",
				CubeListBuilder.create().texOffs(0, 50).addBox(-4, -2, 0, 8, 2, 6),
				PartPose.offset(0, -size / 2.0f, 2));
		return part;
	}

	@Override
	public void setupAnim(SandWurmRenderState state) {
		super.setupAnim(state);

		// Wriggle from side to side, each segment a little behind the one before.
		float speed = state.wurmState == SandWurm.State.LEAPING ? 0.8f : 0.35f;

		for (int i = 0; i < this.segments.length; i++) {
			this.segments[i].yRot = Mth.sin(state.ageInTicks * speed - i * 1.1f) * 0.18f;
		}

		// While eating, each bite goes from 0 (head lifted) to 1 (mouth on the meat) and back.
		boolean feeding = state.wurmState == SandWurm.State.FEEDING;
		float bite = 0.0f;

		if (feeding && state.stateTime >= SandWurm.PEEK_TIME && state.deathTime == 0) {
			bite = 0.5f - 0.5f * Mth.cos(state.stateTime * Mth.TWO_PI / SandWurm.BITE_TIME);
		}

		// Open the fangs while attacking, and snap them shut on each bite of meat.
		float open = state.wurmState == SandWurm.State.LEAPING ? 0.6f : 0.1f;

		if (feeding) {
			open = 0.5f - 0.45f * bite;
		}

		for (int i = 0; i < this.fangs.length; i++) {
			this.fangs[i].xRot = i < 2 ? open : -open;
			this.fangs[i].yRot = i % 2 == 0 ? open : -open;
		}

		this.body.xRot = -state.tilt;

		if (feeding || state.wurmState == SandWurm.State.SINKING) {
			// 0 is completely under the sand and 1 is head fully up.
			float time = state.stateTime - state.deathTime;
			float up = feeding
					? Math.clamp(time / SandWurm.PEEK_TIME, 0.0f, 1.0f)
					: 1.0f - Math.clamp(time / (SandWurm.PEEK_TIME - 2), 0.0f, 1.0f);
			this.poseHeadOut(up, bite);
		}

		if (state.wurmState == SandWurm.State.DIGGING) {
			// Finish a little early so it is fully under before the game hides it.
			// Taking away deathTime stops a dying wurm from carrying on down.
			float progress = Math.clamp((state.stateTime - state.deathTime) / (SandWurm.DIG_TIME - 2), 0.0f, 1.0f);
			// Carry on nose first from the leap (or tip over from a crawl), sliding the whole body into the hole.
			float start = state.fromCrawl ? 0.0f : LANDING_ANGLE;
			float tipTime = state.fromCrawl ? 0.5f : 0.25f;
			float angle = start + (DIVE_ANGLE - start) * Math.min(progress / tipTime, 1.0f);
			float slide = progress * BODY_LENGTH;
			this.body.xRot = angle;
			this.body.y += slide * Mth.sin(angle);
			this.body.z -= slide * Mth.cos(angle);
		}
	}

	/** Stands the neck upright in the sand, so only the head shows, leaning over its food. */
	private void poseHeadOut(float up, float bite) {
		// Where the neck meets the head: well under the sand, rising to half a block above it.
		float neckY = 24.0f - Mth.lerp(up, -18.0f, 8.0f);
		float neckZ = -2.0f;
		// The head hangs 10 pixels in front of the body's pivot, so work backwards from the neck.
		this.body.xRot = NECK_ANGLE;
		this.body.y = neckY - 10.0f * Mth.sin(NECK_ANGLE);
		this.body.z = neckZ + 10.0f * Mth.cos(NECK_ANGLE);
		// Nose up as it breaks the surface, then level, dipping down to bite.
		float pitch = Mth.lerp(up, -1.2f, -0.3f + 0.9f * bite);
		this.head.xRot = pitch - NECK_ANGLE;

		for (ModelPart segment : this.segments) {
			segment.yRot = 0.0f;
		}
	}
}
