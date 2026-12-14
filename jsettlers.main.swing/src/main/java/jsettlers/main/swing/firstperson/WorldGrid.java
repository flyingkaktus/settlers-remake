package jsettlers.main.swing.firstperson;

import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.movable.EDirection;
import jsettlers.graphics.map.draw.DrawConstants;

/** Unproject the staggered rows to a horizontal plane with six equidistant neighbours. */
final class WorldGrid {
	static final float ROW = (float) Math.sqrt(0.75);
	static final float PIXELS = DrawConstants.DISTANCE_X;
	static final float PITCH = (float) Math.asin(DrawConstants.DISTANCE_Y / (PIXELS * ROW));
	static final float HEIGHT = 2f / (PIXELS * (float) Math.cos(PITCH));

	private WorldGrid() {}

	static float x(float column, float row) {
		return column - 0.5f * row;
	}

	static float z(float row) {
		return row * ROW;
	}

	static float distance(float dx, float dy) {
		return (float) Math.hypot(x(dx, dy), z(dy));
	}

	static float angle(float dx, float dy) {
		return (float) Math.atan2(z(dy), x(dx, dy));
	}

	static EDirection frame(EDirection direction, float cameraDx, float cameraDy) {
		// Looking north in world space reproduces the six original bird-view frames.
		double turn = Math.PI / 2 - angle(cameraDx, cameraDy);
		int steps = (int) Math.round(turn * 3 / Math.PI);
		return EDirection.VALUES[Math.floorMod(direction.ordinal() + steps, 6)];
	}

	static float height(IGraphicsGrid map, float x, float y) {
		x = Math.max(0, Math.min(map.getWidth() - 1, x));
		y = Math.max(0, Math.min(map.getHeight() - 1, y));
		int col = Math.min((int) x, map.getWidth() - 2);
		int row = Math.min((int) y, map.getHeight() - 2);
		float u = x - col, v = y - row;
		// Background splits each cell along (0,0) -> (1,1). Only sample the triangle underfoot.
		float a = map.getVisibleHeightAt(col, row);
		float b = map.getVisibleHeightAt(col + 1, row + 1);
		float c = u > v ? map.getVisibleHeightAt(col + 1, row) : map.getVisibleHeightAt(col, row + 1);
		return HEIGHT * (a * (1 - Math.max(u, v)) + b * Math.min(u, v) + c * Math.abs(u - v));
	}
}
