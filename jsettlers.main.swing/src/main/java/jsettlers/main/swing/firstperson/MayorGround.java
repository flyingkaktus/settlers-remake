package jsettlers.main.swing.firstperson;

import java.util.HashSet;
import java.util.Set;

import jsettlers.common.buildings.IBuilding;
import jsettlers.common.landscape.ELandscapeType;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.map.shapes.HexGridArea;
import jsettlers.common.mapobject.EMapObjectType;
import jsettlers.common.mapobject.IMapObject;
import jsettlers.common.player.IPlayer;
import jsettlers.common.position.RelativePoint;
import jsettlers.common.position.ShortPoint2D;
import jsettlers.graphics.map.firstperson.FirstPersonRendererProvider;

/** Coordinates here are terrain vertices, without the camera's half-tile offset. */
final class MayorGround {
	private static final int SPAWN_SEARCH_RADIUS = 18;
	private static final int BUILDING_SCAN_RADIUS = 24;

	private MayorGround() {}

	private static int wet(IGraphicsGrid map, int x, int y) {
		ELandscapeType type = map.getVisibleLandscapeTypeAt(x, y);
		return type == null || type.isWater() || type.isRiver() ? 1 : 0;
	}

	private static boolean comfortableGround(IGraphicsGrid map, int x, int y) {
		ELandscapeType type = map.getVisibleLandscapeTypeAt(x, y);
		return type != null && !type.isBlocking && !type.isWater() && !type.isRiver()
				&& !ELandscapeType.MOUNTAIN_TYPES.contains(type)
				&& !ELandscapeType.MOOR_TYPES.contains(type)
				&& !ELandscapeType.SNOW_TYPES.contains(type);
	}

	static boolean dry(IGraphicsGrid map, float x, float y) {
		if (x < 0 || y < 0 || x > map.getWidth()-1 || y > map.getHeight()-1) return false;
		int col = Math.min((int)x, map.getWidth()-2);
		int row = Math.min((int)y, map.getHeight()-2);
		float u = x-col, v = y-row;
		// Match the two triangles used by WorldGrid.height. Leave a small margin for the feet.
		float water = wet(map, col, row) * (1 - Math.max(u, v))
				+ wet(map, col+1, row+1) * Math.min(u, v)
				+ wet(map, col + (u > v ? 1 : 0), row + (u > v ? 0 : 1)) * Math.abs(u-v);
		return water < 0.4f;
	}

	static float walkFraction(IGraphicsGrid map, float x, float y, float dx, float dy) {
		// Check the whole stride so a slow frame or high movement speed cannot skip a river.
		int steps = Math.max(1, (int)Math.ceil(WorldGrid.distance(dx, dy) * 10));
		for (int i = 1; i <= steps; i++) {
			float t = (float)i / steps;
			if (!dry(map, x + dx*t, y + dy*t)) {
				float safe = (float)(i-1) / steps;
				for (int j = 0; j < 6; j++) {
					float mid = (safe + t) * .5f;
					if (dry(map, x + dx*mid, y + dy*mid)) safe = mid;
					else t = mid;
				}
				return safe;
			}
		}
		return 1;
	}

	static ShortPoint2D nearestLand(IGraphicsGrid map, int x, int y) {
		x = Math.max(0, Math.min(map.getWidth()-1, x));
		y = Math.max(0, Math.min(map.getHeight()-1, y));
		for (ShortPoint2D p : new HexGridArea(x, y, map.getWidth() + map.getHeight())) {
			if (p.x >= 0 && p.y >= 0 && p.x < map.getWidth() && p.y < map.getHeight() && wet(map, p.x, p.y) == 0) return p;
		}
		return null;
	}

	/**
	 * Finds a prominent, unobstructed open-ground spot near the starting settlement:
	 * clear of building footprints (including 3D tower walls), material stacks, trees, stones,
	 * and other settlers, preferring own territory slightly in front of or beside the settlement center.
	 */
	static ShortPoint2D bestSpawn(IGraphicsGrid map, int centerX, int centerY) {
		int w = map.getWidth(), h = map.getHeight();
		int cx = Math.max(0, Math.min(w - 1, centerX));
		int cy = Math.max(0, Math.min(h - 1, centerY));
		byte playerId = FirstPersonRendererProvider.getMayorPlayerId();

		// Collect all building footprints (plus 1-tile safety margin) near the start area,
		// and anchor near our own starting building/tower if one is present.
		Set<Long> buildingZone = new HashSet<>();
		int anchorX = cx, anchorY = cy;
		int bestOwnBuildingDist = Integer.MAX_VALUE;
		for (ShortPoint2D p : new HexGridArea(cx, cy, BUILDING_SCAN_RADIUS)) {
			if (p.x < 0 || p.y < 0 || p.x >= w || p.y >= h) continue;
			IMapObject o = map.getVisibleMapObjectsAt(p.x, p.y);
			while (o != null) {
				if (o.getObjectType() == EMapObjectType.BUILDING && o instanceof IBuilding) {
					IBuilding b = (IBuilding) o;
					if (b.getPlayer() != null && b.getPlayer().getPlayerId() == playerId) {
						int d = p.getOnGridDistTo(cx, cy);
						if (d < bestOwnBuildingDist) {
							bestOwnBuildingDist = d;
							anchorX = p.x;
							anchorY = p.y;
						}
					}
					RelativePoint[] protectedTiles = b.getBuildingVariant() != null
							? b.getBuildingVariant().getProtectedTiles() : null;
					if (protectedTiles != null && protectedTiles.length > 0) {
						for (RelativePoint rp : protectedTiles) {
							int tx = rp.calculateX(p.x), ty = rp.calculateY(p.y);
							for (ShortPoint2D n : new HexGridArea(tx, ty, 1)) {
								buildingZone.add(pack(n.x, n.y));
							}
						}
					} else {
						for (ShortPoint2D n : new HexGridArea(p.x, p.y, 4)) {
							buildingZone.add(pack(n.x, n.y));
						}
					}
				}
				o = o.getNextObject();
			}
		}

		ShortPoint2D best = null;
		float bestScore = Float.POSITIVE_INFINITY;
		for (ShortPoint2D p : new HexGridArea(anchorX, anchorY, 1, SPAWN_SEARCH_RADIUS)) {
			if (p.x < 1 || p.y < 1 || p.x >= w - 1 || p.y >= h - 1) continue;
			if (!comfortableGround(map, p.x, p.y)) continue;
			if (buildingZone.contains(pack(p.x, p.y))) continue;
			if (map.getVisibleMapObjectsAt(p.x, p.y) != null) continue;
			if (map.getMovableAt(p.x, p.y) != null) continue;

			int nearbyBlockers = 0;
			int ring2Blockers = 0;
			for (ShortPoint2D n : new HexGridArea(p.x, p.y, 1, 2)) {
				if (n.x < 0 || n.y < 0 || n.x >= w || n.y >= h) {
					nearbyBlockers++;
					continue;
				}
				int r = p.getOnGridDistTo(n);
				boolean cluttered = !comfortableGround(map, n.x, n.y)
						|| buildingZone.contains(pack(n.x, n.y))
						|| hasClutter(map.getVisibleMapObjectsAt(n.x, n.y));
				if (cluttered) {
					if (r <= 1) nearbyBlockers++;
					else ring2Blockers++;
				}
			}

			IPlayer owner = map.getPlayerAt(p.x, p.y);
			boolean ownLand = owner != null && owner.getPlayerId() == playerId;
			int dist = p.getOnGridDistTo(anchorX, anchorY);
			int dy = p.y - anchorY;

			// Lower score is better: prefer own open clearing ~6-7 tiles from tower, slightly in front/beside it.
			float score = Math.abs(dist - 6.5f) * 1.6f;
			if (!ownLand) score += 25f;
			score += nearbyBlockers * 8f;
			score += ring2Blockers * 1.2f;
			// Prefer standing in front of / beside the tower (higher y = lower on screen, never behind tall 3D roof).
			if (dy < -1) score += (-1 - dy) * 2.5f;

			if (score < bestScore) {
				bestScore = score;
				best = p;
			}
		}
		return best != null ? best : nearestLand(map, cx, cy);
	}

	private static boolean hasClutter(IMapObject o) {
		while (o != null) {
			EMapObjectType t = o.getObjectType();
			if (t == EMapObjectType.BUILDING || t == EMapObjectType.STACK_OBJECT
					|| t == EMapObjectType.TREE_ADULT || t == EMapObjectType.TREE_GROWING || t == EMapObjectType.TREE_DEAD
					|| t == EMapObjectType.STONE || t == EMapObjectType.CUT_OFF_STONE
					|| t == EMapObjectType.FLAG_DOOR || t == EMapObjectType.FLAG_ROOF) {
				return true;
			}
			o = o.getNextObject();
		}
		return false;
	}

	private static long pack(int x, int y) {
		return (((long) x) << 32) | (y & 0xffffffffL);
	}

	static void spawn(IGraphicsGrid map, int x, int y) {
		ShortPoint2D land;
		try {
			land = bestSpawn(map, x, y);
		} catch (RuntimeException | AssertionError e) {
			land = nearestLand(map, x, y);
		}
		if (land != null) FirstPersonRendererProvider.setMayorPosition(land.x + .5f, land.y + .5f);
	}
}
