package jsettlers.main.swing.firstperson;

import java.lang.reflect.Proxy;
import org.junit.Test;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.material.EMaterialType;
import jsettlers.common.movable.EDirection;
import jsettlers.common.position.ShortPoint2D;

import static org.junit.Assert.*;

public class CarryTargetTest {
	@Test
	public void roundsAllSixDirectionsOnTheStaggeredGrid() {
		for (EDirection dir : EDirection.VALUES) {
			int x = dir.gridDeltaX, y = dir.gridDeltaY;
			assertEquals(new ShortPoint2D(10 + x, 12 + y),
					CarryTarget.nearest(10, 12, WorldGrid.x(x, y), WorldGrid.z(y)));
		}
	}

	@Test
	public void neverSubstitutesAnotherTileForABlockedOrHiddenTarget() {
		IGraphicsGrid map = (IGraphicsGrid) Proxy.newProxyInstance(getClass().getClassLoader(),
				new Class<?>[]{IGraphicsGrid.class}, (proxy, method, args) -> {
					switch (method.getName()) {
						case "getWidth":
						case "getHeight": return (short) 32;
						case "getVisibleStatus": return (byte) ((int) args[1] == 10 ? 100 : 0);
						case "canDropMaterial": return (int) args[0] == 14;
						default: throw new AssertionError(method);
					}
				});
		assertEquals(new ShortPoint2D(14, 10), CarryTarget.find(map, (byte) 0, EMaterialType.COAL, 10, 10, 0, 0).getPosition());
		assertNull(CarryTarget.find(map, (byte) 0, EMaterialType.COAL, 11, 10, 0, 0));
		assertNull(CarryTarget.find(map, (byte) 0, EMaterialType.COAL, 10, 11, 0, 0));
		assertNull(CarryTarget.find(map, (byte) 0, EMaterialType.COAL, 31, 10, 0, 0));
	}
}
