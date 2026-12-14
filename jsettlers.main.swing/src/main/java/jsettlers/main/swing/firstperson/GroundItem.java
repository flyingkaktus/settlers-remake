package jsettlers.main.swing.firstperson;

import org.joml.Matrix4f;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.material.EMaterialType;

/** The original stack frame already includes a view of its top surface. */
final class GroundItem {
	private GroundItem() {}

	static Matrix4f ground(IGraphicsGrid map, float x, float y) {
		float slopeX = WorldGrid.height(map, x+.5f, y) - WorldGrid.height(map, x-.5f, y);
		float slopeZ = WorldGrid.height(map, x+.25f, y+.5f) - WorldGrid.height(map, x-.25f, y-.5f);
		return new Matrix4f().translation(WorldGrid.x(x,y), WorldGrid.height(map,x,y)+.016f, WorldGrid.z(y))
				.m01(slopeX).m21(slopeZ / WorldGrid.ROW);
	}

	/** The crown moves across the frame as the tree falls. Keep the stump on its tile. */
	static Matrix4f fallingTree(Matrix4f ground, LiveSettlerTextureCache.Entry entry, int frame, float boost) {
		float tilt = frame == 10 ? 0 : Math.min(frame / 3f, 1f) * 1.24f;
		float center = (entry.left + entry.width * .5f) / WorldGrid.PIXELS;
		return new Matrix4f(ground).translate(center, 0, 0).rotateX(-tilt)
				.scale(entry.width / WorldGrid.PIXELS, entry.height * boost / WorldGrid.PIXELS, 1);
	}

	static float tilt(EMaterialType type, int count) {
		switch (type) {
			case HAMMER: case PICK: case AXE: case SAW: case SCYTHE: case FISHINGROD:
			case BLADE: case BOW: case SPEAR: case SWORD:
				return 1.18f;
			case STONE: case GOLD: case IRON: case PLANK: case TRUNK:
				return Math.max(.44f, 1.02f - .09f * (count - 1));
			default: return .32f;
		}
	}
}
