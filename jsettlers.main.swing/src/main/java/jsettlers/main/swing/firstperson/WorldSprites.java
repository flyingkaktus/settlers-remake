package jsettlers.main.swing.firstperson;

import jsettlers.common.material.EMaterialType;
import jsettlers.common.mapobject.IMapObject;
import jsettlers.common.mapobject.ISpecializedMapObject;
import jsettlers.common.mapobject.IStackMapObject;
import jsettlers.common.movable.EDirection;
import jsettlers.graphics.image.Image;
import jsettlers.graphics.image.sequence.Sequence;
import jsettlers.graphics.map.draw.ImageProvider;
import jsettlers.graphics.map.draw.MapObjectDrawer;

/** Read the running game's original frames, including pile quantities and growth stages. */
final class WorldSprites {
	private WorldSprites() {}

	static Image singleItem(EMaterialType type) {
		return frame(type.getStackIndex(), 0);
	}

	static Image border() {
		return ImageProvider.getInstance().getSettlerSequence(13, 65).getImageSafe(0, () -> "border-indicator");
	}

	static Image arrow(EDirection direction, float progress) {
		int sequence;
		switch (direction) {
			case SOUTH_WEST: sequence = 100; break;
			case WEST: sequence = 101; break;
			case NORTH_WEST: sequence = 102; break;
			case NORTH_EAST: sequence = 103; break;
			case EAST:
			case SOUTH_EAST:
			default: sequence = 104; break;
		}
		int index = Math.max(0, Math.min(2, Math.round(progress * 2)));
		return frame(sequence, index);
	}

	static Image image(IMapObject object, int x, int y, int tick) {
		float progress = object.getStateProgress();
		switch (object.getObjectType()) {
			case TREE_ADULT: return MapObjectDrawer.treeImage(x, y, 1, tick);
			case TREE_GROWING: return MapObjectDrawer.treeImage(x, y, progress, tick);
			case TREE_BURNING: {
				Sequence<? extends Image> seq = ImageProvider.getInstance().getSettlerSequence(1, 124);
				int len = seq.length();
				return len > 0 ? seq.getImageSafe(Math.floorMod((tick + x + y) * 5, len), null) : null;
			}
			case CORN_GROWING: return frame(23, (int) (progress * 7));
			case CORN_ADULT: return frame(23, 7);
			case CORN_DEAD: return frame(23, 8);
			case WINE_GROWING: return frame(25, (int) (progress * 3));
			case WINE_HARVESTABLE: return frame(25, 3);
			case WINE_DEAD: return frame(25, 0);
			case RICE_GROWING: return frame(24, (int) (progress * 5));
			case RICE_HARVESTABLE: return frame(24, 5);
			case RICE_DEAD: return frame(24, 0);
			case STONE: return frame(31, Math.max(0, Math.min(12, 12 - (int) progress)));
			case CUT_OFF_STONE: return frame(31, 12);
			case GHOST: return byProgress(12, 27, progress);
			case BUILDING_DECONSTRUCTION_SMOKE: return byProgress(13, 38, progress);
			case SPELL_EFFECT:
				return object instanceof ISpecializedMapObject
						? byProgress(1, ((ISpecializedMapObject) object).getAnimation(), progress) : null;
			case FOUND_COAL: return byProgress(94, progress);
			case FOUND_GEMSTONE: return byProgress(95, progress);
			case FOUND_GOLD: return byProgress(96, progress);
			case FOUND_IRON: return byProgress(97, progress);
			case FOUND_BRIMSTONE: return byProgress(98, progress);
			case FOUND_NOTHING: return byProgress(99, progress);
			case BUILDINGSITE_SIGN: return byProgress(93, progress);
			case BUILDINGSITE_POST: return byProgress(92, progress);
			case STACK_OBJECT:
				IStackMapObject stack = (IStackMapObject) object;
				int count = stack.getSize();
				int index = stack.getMaterialType().getStackIndex();
				return count > 0 && index > 0 ? frame(index, count - 1) : null;
			default: return null;
		}
	}

	private static Image byProgress(int sequence, float progress) {
		return byProgress(1, sequence, progress);
	}

	private static Image byProgress(int file, int sequence, float progress) {
		Sequence<? extends Image> frames = ImageProvider.getInstance().getSettlerSequence(file, sequence);
		int len = frames.length();
		if (len <= 0) return null;
		int idx = Math.max(0, Math.min((int) (progress * len), len - 1));
		return frames.getImageSafe(idx, null);
	}

	private static Image frame(int sequence, int index) {
		return ImageProvider.getInstance().getSettlerSequence(1, sequence).getImageSafe(index, null);
	}
}
