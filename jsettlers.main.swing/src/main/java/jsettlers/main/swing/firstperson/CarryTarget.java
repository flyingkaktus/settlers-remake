package jsettlers.main.swing.firstperson;

import jsettlers.common.CommonConstants;
import jsettlers.common.action.CarryMaterialAction;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.mapobject.IMapObject;
import jsettlers.common.mapobject.IStackMapObject;
import jsettlers.common.material.EMaterialType;
import jsettlers.common.player.IPlayer;
import jsettlers.common.position.ShortPoint2D;

final class CarryTarget {
	private CarryTarget() {}

	static CarryMaterialAction find(IGraphicsGrid map, byte player, EMaterialType held,
			float cx, float cy, float yaw, float pitch) {
		float fx = (float) Math.cos(yaw), fz = (float) Math.sin(yaw);
		// Looking down brings both the pickup focus and the drop point closer.
		float reach = Math.max(1.2f, Math.min(3.9f, 3.75f + 2.8f * pitch));
		if (held != EMaterialType.NO_MATERIAL) {
			ShortPoint2D tile = nearest(cx, cy, fx * reach, fz * reach);
			return visible(map, tile.x, tile.y) && map.canDropMaterial(tile.x, tile.y, player, held)
					? new CarryMaterialAction(tile, held, false) : null;
		}
		CarryMaterialAction best = null;
		float score = Float.MAX_VALUE;
		for (int y = (int) cy - 5; y <= (int) cy + 5; y++) {
			for (int x = (int) cx - 5; x <= (int) cx + 5; x++) {
				float dx = WorldGrid.x(x - cx, y - cy), dz = WorldGrid.z(y - cy);
				float ahead = dx * fx + dz * fz, side = Math.abs(dx * fz - dz * fx);
				float distance = dx * dx + dz * dz;
				if (distance > 4.5f * 4.5f || (distance > .64f && ahead < .66f * side)) continue;
				// Prefer the stack under the player's gaze over one underfoot.
				float rank = (ahead - reach) * (ahead - reach) + 5 * side * side;
				if (rank >= score || !visible(map, x, y) || map.isBuilding(x, y)) continue;
				for (IMapObject o = map.getVisibleMapObjectsAt(x, y); o != null; o = o.getNextObject()) {
					if (!(o instanceof IStackMapObject)) continue;
					IStackMapObject stack = (IStackMapObject) o;
					IPlayer owner = map.getPlayerAt(x, y);
					if (stack.getSize() > 0 && stack.getMaterialType().isDroppable()
							&& owner != null && owner.getPlayerId() == player) {
						score = rank;
						best = new CarryMaterialAction(new ShortPoint2D(x, y), stack.getMaterialType(), true);
					}
					break;
				}
			}
		}
		return best;
	}

	private static boolean visible(IGraphicsGrid map, int x, int y) {
		return x >= 0 && y >= 0 && x < map.getWidth() && y < map.getHeight()
				&& map.getVisibleStatus(x, y) > CommonConstants.FOG_OF_WAR_EXPLORED;
	}

	static ShortPoint2D nearest(float cx, float cy, float dx, float dz) {
		float row = cy + dz / WorldGrid.ROW;
		float column = cx + dx + (row - cy) * .5f;
		int y = (int) Math.floor(row);
		int a = Math.round(column + .5f * (y - row));
		int b = Math.round(column + .5f * (y + 1 - row));
		return WorldGrid.distance(a - column, y - row) <= WorldGrid.distance(b - column, y + 1 - row)
				? new ShortPoint2D(a, y) : new ShortPoint2D(b, y + 1);
	}
}
