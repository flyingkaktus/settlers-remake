package jsettlers.main.swing.firstperson;

import java.lang.reflect.Proxy;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.Test;

import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.movable.EDirection;
import jsettlers.graphics.map.draw.DrawConstants;
import jsettlers.graphics.map.geometry.MapCoordinateConverter;

import static org.junit.Assert.assertEquals;

public class WorldGridTest {
	private static final float EPS = 0.0001f;

	@Test
	public void sixNeighboursProjectToOriginalMap() {
		MapCoordinateConverter map = MapCoordinateConverter.get(DrawConstants.DISTANCE_X, DrawConstants.DISTANCE_Y, (short) 64, (short) 64);
		Matrix4f projection = new Matrix4f().scale(WorldGrid.PIXELS).rotateX(WorldGrid.PITCH);
		for (EDirection dir : EDirection.VALUES) {
			int x = dir.gridDeltaX, y = dir.gridDeltaY;
			assertEquals(1f, WorldGrid.distance(x, y), EPS);
			Vector3f screen = projection.transformPosition(new Vector3f(WorldGrid.x(x, y), 3 * WorldGrid.HEIGHT, WorldGrid.z(y)));
			assertEquals(map.getViewX(20 + x, 20 + y, 3) - map.getViewX(20, 20, 0), screen.x, EPS);
			assertEquals(map.getViewY(20 + x, 20 + y, 3) - map.getViewY(20, 20, 0), screen.y, EPS);
			assertEquals(dir, WorldGrid.frame(dir, 1, 2));
			assertEquals(dir.getInverseDirection(), WorldGrid.frame(dir, -1, -2));
		}
	}

	@Test
	public void feetFollowBothTerrainTrianglesAndEdges() {
		byte[][] heights = {{0, 4}, {8, 2}};
		IGraphicsGrid grid = (IGraphicsGrid) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{IGraphicsGrid.class},
				(proxy, method, args) -> {
					switch (method.getName()) {
						case "getWidth":
						case "getHeight": return (short) 2;
						case "getVisibleHeightAt": return heights[(int) args[0]][(int) args[1]];
						default: throw new AssertionError(method);
					}
				});
		assertEquals(WorldGrid.HEIGHT, WorldGrid.height(grid, 0.5f, 0.5f), EPS);
		assertEquals(4.5f * WorldGrid.HEIGHT, WorldGrid.height(grid, 0.75f, 0.25f), EPS);
		assertEquals(2.5f * WorldGrid.HEIGHT, WorldGrid.height(grid, 0.25f, 0.75f), EPS);
		assertEquals(4 * WorldGrid.HEIGHT, WorldGrid.height(grid, -1, 2), EPS);
	}

	@Test
	public void modelPreservesProportionsAreaAndGroundAnchor() {
		GlbLoader.Model model = new GlbLoader.Model();
		model.bboxMin = new float[]{-1, -1, -1};
		model.bboxMax = new float[]{1, 3, 1};
		model.positions = new float[]{-1,-1,-1, -1,-1,1, 1,-1,-1, 1,-1,1, 0,3,0};
		BuildingPlacement fit = new BuildingPlacement(model, 77, 117, -31, -93);
		Matrix4f view = fit.apply(new Matrix4f().scale(WorldGrid.PIXELS).rotateX(WorldGrid.PITCH), BuildingPlacement.YAW);
		float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
		float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
		for (int i = 0; i < model.positions.length; i += 3) {
			Vector3f point = view.transformPosition(new Vector3f(model.positions[i], model.positions[i + 1], model.positions[i + 2]));
			minX = Math.min(minX, point.x);
			minY = Math.min(minY, point.y);
			maxX = Math.max(maxX, point.x);
			maxY = Math.max(maxY, point.y);
		}
		assertEquals(7.5f, (minX + maxX) * 0.5f, EPS);
		assertEquals(-24, minY, EPS);
		assertEquals(77 * 117, (maxX - minX) * (maxY - minY), 0.01f);
		Vector3f scale = view.getScale(new Vector3f());
		assertEquals(scale.x, scale.y, EPS);
		assertEquals(scale.x, scale.z, EPS);
	}
}
