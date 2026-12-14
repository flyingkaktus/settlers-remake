package jsettlers.main.swing.firstperson;

import java.lang.reflect.Proxy;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.Test;

import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.material.EMaterialType;

import static org.junit.Assert.*;

public class GroundItemTest {
	@Test
	public void toolsLieLowerThanStacksAndPilesRiseWithCount() {
		assertTrue(GroundItem.tilt(EMaterialType.HAMMER, 1) > GroundItem.tilt(EMaterialType.COAL, 1));
		assertTrue(GroundItem.tilt(EMaterialType.IRON, 1) > GroundItem.tilt(EMaterialType.IRON, 8));
	}

	@Test
	public void contactPlaneFollowsBothGridAxes() {
		IGraphicsGrid map = (IGraphicsGrid) Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{IGraphicsGrid.class}, (proxy, method, args) -> {
					if (method.getName().equals("getVisibleHeightAt")) return (byte) ((int) args[0] + (int) args[1]);
					return (short) 32;
				});
		Matrix4f plane = GroundItem.ground(map, 5, 6);
		for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
			Vector3f point = plane.transformPosition(new Vector3f(WorldGrid.x(dx, dy), 0, WorldGrid.z(dy)));
			assertEquals(WorldGrid.height(map, 5+dx, 6+dy) + .016f, point.y, .0001f);
		}
	}
}
