package jsettlers.main.swing.firstperson;

import java.lang.reflect.Proxy;

import org.joml.Vector3f;
import org.joml.Vector4f;
import org.junit.Test;

import jsettlers.common.map.IGraphicsGrid;
import jsettlers.graphics.map.draw.DrawConstants;
import jsettlers.graphics.map.geometry.MapCoordinateConverter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PovTransitionTest {
	private static IGraphicsGrid hillyGrid(int size) {
		return (IGraphicsGrid) Proxy.newProxyInstance(PovTransitionTest.class.getClassLoader(),
				new Class<?>[]{IGraphicsGrid.class}, (proxy, method, args) -> {
					switch (method.getName()) {
						case "getWidth":
						case "getHeight": return (short) size;
						case "getVisibleHeightAt": {
							int x = (int) args[0], y = (int) args[1];
							return (byte) Math.max(0, Math.min(40, 6 + ((x - 32) / 3) + ((y - 32) / 4)));
						}
						default: throw new AssertionError(method);
					}
				});
	}

	@Test
	public void startPoseMatches2dMapPixels() {
		IGraphicsGrid grid = hillyGrid(64);
		int width = 1280, height = 720;
		float zoom = 3.0f;
		MapCoordinateConverter converter = MapCoordinateConverter.get(
				DrawConstants.DISTANCE_X, DrawConstants.DISTANCE_Y, (short) 64, (short) 64);

		int centerTileX = 32, centerTileY = 30;
		float centerH = grid.getVisibleHeightAt(centerTileX, centerTileY);
		float centerViewX = converter.getViewX(centerTileX, centerTileY, centerH);
		float centerViewY = converter.getViewY(centerTileX, centerTileY, centerH);

		jsettlers.graphics.map.MapDrawContext ctx = new jsettlers.graphics.map.MapDrawContext(grid);
		ctx.setSize(width, height);
		ctx.getScreen().setZoom(zoom, null);
		ctx.setSize(width, height);
		ctx.scrollTo(new jsettlers.common.position.ShortPoint2D(centerTileX, centerTileY));

		PovTransition transition = new PovTransition();
		transition.startEntry(grid, ctx, width, height);

		Vector3f povEye = new Vector3f(WorldGrid.x(35, 28), WorldGrid.height(grid, 35, 28) + 2.15f, WorldGrid.z(28));
		PovTransition.Pose pose = transition.evaluate(grid, povEye, -0.4f, 0.05f, width, height, new PovTransition.Pose());

		assertEquals(0f, pose.progress, 1e-5f);
		assertEquals(0f, pose.haze, 1e-5f);
		assertEquals(1f / (float) Math.cos(WorldGrid.PITCH), pose.billboardBoost, 1e-4f);

		int offsetX = (int) (-ctx.getScreen().getLeft() + 0.5f);
		int offsetY = (int) (-ctx.getScreen().getBottom() + 0.5f);
		// Check that tiles near the viewport center project to the same screen pixel as the 2D map.
		for (int dy = -3; dy <= 3; dy++) {
			for (int dx = -4; dx <= 4; dx++) {
				int tx = centerTileX + dx, ty = centerTileY + dy;
				int th = grid.getVisibleHeightAt(tx, ty);
				float expectedSx = (converter.getViewX(tx, ty, th) + offsetX) * zoom;
				float expectedSy = (converter.getViewY(tx, ty, th) + offsetY) * zoom;

				Vector4f clip = pose.pv.transform(new Vector4f(WorldGrid.x(tx, ty), th * WorldGrid.HEIGHT, WorldGrid.z(ty), 1f));
				float actualSx = (0.5f + 0.5f * clip.x / clip.w) * width;
				float actualSy = (0.5f + 0.5f * clip.y / clip.w) * height;
				assertEquals("x mismatch at " + tx + "," + ty, expectedSx, actualSx, 6.0f);
				assertEquals("y mismatch at " + tx + "," + ty, expectedSy, actualSy, 6.0f);
			}
		}
	}

	@Test
	public void transitionZoomsMonotonicallyAndArrivesAtExactPov() {
		IGraphicsGrid grid = hillyGrid(64);
		int width = 1280, height = 720;
		jsettlers.graphics.map.MapDrawContext ctx = new jsettlers.graphics.map.MapDrawContext(grid);
		ctx.setSize(width, height);
		ctx.getScreen().setZoom(3f, null);
		ctx.setSize(width, height);
		ctx.scrollTo(new jsettlers.common.position.ShortPoint2D(32, 32));

		PovTransition transition = new PovTransition();
		transition.startEntry(grid, ctx, width, height);
		Vector3f povEye = new Vector3f(WorldGrid.x(34, 30), WorldGrid.height(grid, 34, 30) + 1.48f, WorldGrid.z(30));
		float povYaw = 2.6f; // wraps past -PI from MAP_YAW (-PI/2)
		float povPitch = 0.055f;

		PovTransition.Pose pose = new PovTransition.Pose();
		float prevVisible = Float.POSITIVE_INFINITY;
		float prevFov = 0f;
		for (int i = 0; i <= 20; i++) {
			transition.evaluate(grid, povEye, povYaw, povPitch, width, height, pose);
			assertTrue("visibleHeight should decrease monotonically", pose.visibleHeight <= prevVisible + 1e-4f);
			assertTrue("fov should increase monotonically", pose.fovDeg >= prevFov - 1e-4f);
			prevVisible = pose.visibleHeight;
			prevFov = pose.fovDeg;
			transition.advance(0.05f);
		}

		assertFalse(transition.isActive());
		transition.evaluate(grid, povEye, povYaw, povPitch, width, height, pose);
		assertEquals(povEye.x, pose.eye.x, 1e-4f);
		assertEquals(povEye.y, pose.eye.y, 1e-4f);
		assertEquals(povEye.z, pose.eye.z, 1e-4f);
		assertEquals(povYaw, pose.yaw, 1e-4f);
		assertEquals(povPitch, pose.pitch, 1e-4f);
		assertEquals(PovTransition.POV_FOV_DEG, pose.fovDeg, 1e-4f);
		assertEquals(1f, pose.haze, 1e-4f);
		assertEquals(1f, pose.billboardBoost, 1e-4f);
	}

	@Test
	public void shortestAngleWrapsAcrossPiBoundary() {
		float delta = PovTransition.shortestAngleDelta((float) (-Math.PI / 2), (float) (3.0 * Math.PI / 4));
		assertEquals((float) (-3.0 * Math.PI / 4), delta, 1e-4f);
		float delta2 = PovTransition.shortestAngleDelta((float) (-Math.PI / 2), (float) (-Math.PI / 4));
		assertEquals((float) (Math.PI / 4), delta2, 1e-4f);
	}

	@Test
	public void midFlightReversalWorksInBothDirections() {
		IGraphicsGrid grid = hillyGrid(64);
		jsettlers.graphics.map.MapDrawContext ctx = new jsettlers.graphics.map.MapDrawContext(grid);
		ctx.setSize(1280, 720);
		ctx.scrollTo(new jsettlers.common.position.ShortPoint2D(32, 32));

		PovTransition transition = new PovTransition();
		transition.startEntry(grid, ctx, 1280, 720);
		transition.advance(0.30f);
		float midProgress = transition.progress();
		assertTrue(midProgress > 0.2f && midProgress < 0.8f);

		// Scroll out mid-entry -> reverses smoothly back toward 0.
		assertTrue(transition.startExit(grid, ctx, 1280, 720, false));
		assertTrue(transition.isExiting());
		transition.advance(0.15f);
		assertTrue(transition.progress() < midProgress);

		// Scroll back in mid-exit -> resumes toward 1.
		assertTrue(transition.resumeEntry());
		assertFalse(transition.isExiting());
		transition.advance(1.0f);
		assertFalse(transition.isActive());
		assertEquals(1f, transition.progress(), 1e-5f);
		assertFalse(transition.consumeExitFinished());

		// Full exit to 0 signals exitFinished once.
		assertTrue(transition.startExit(grid, ctx, 1280, 720, true));
		transition.advance(1.0f);
		assertFalse(transition.isActive());
		assertEquals(0f, transition.progress(), 1e-5f);
		assertTrue(transition.consumeExitFinished());
		assertFalse(transition.consumeExitFinished());
	}
}
