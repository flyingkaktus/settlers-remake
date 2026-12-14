package jsettlers.main.swing.firstperson;

import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.util.Arrays;

import org.junit.Test;
import jsettlers.common.buildings.BuildingVariant;
import jsettlers.common.buildings.EBuildingType;
import jsettlers.common.buildings.IBuilding;
import jsettlers.common.landscape.ELandscapeType;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.mapobject.EMapObjectType;
import jsettlers.common.mapobject.IMapObject;
import jsettlers.common.player.ECivilisation;
import jsettlers.common.player.IPlayer;
import jsettlers.common.position.ShortPoint2D;
import jsettlers.graphics.map.firstperson.FirstPersonRendererProvider;

import static jsettlers.common.landscape.ELandscapeType.*;
import static org.junit.Assert.*;

public class MayorGroundTest {
	private static IGraphicsGrid stripe(ELandscapeType type) {
		return (IGraphicsGrid) Proxy.newProxyInstance(IGraphicsGrid.class.getClassLoader(),
				new Class<?>[]{IGraphicsGrid.class}, (proxy, method, args) -> {
					switch (method.getName()) {
						case "getWidth":
						case "getHeight": return (short) 9;
						case "getVisibleLandscapeTypeAt": return (int)args[0] == 4 ? type : SAND;
						default: throw new AssertionError(method);
					}
				});
	}

	@Test
	public void everyWaterDepthAndRiverStopsLongStridesFromBothBanks() {
		for (ELandscapeType type : Arrays.asList(WATER1, WATER2, WATER3, WATER4, WATER5, WATER6, WATER7, WATER8,
				RIVER1, RIVER2, RIVER3, RIVER4)) {
			IGraphicsGrid map = stripe(type);
			assertEquals(.4f, MayorGround.walkFraction(map, 1, 1, 6, 4), .001f);
			assertEquals(.4f, MayorGround.walkFraction(map, 7, 7, -6, -4), .001f);
			assertFalse(MayorGround.dry(map, 4, 4));
			assertTrue(MayorGround.dry(map, 3, 4));
		}
	}

	@Test
	public void walkingAlongTheBankAndSpawningOnLandRemainPossible() {
		IGraphicsGrid map = stripe(WATER1);
		assertEquals(1f, MayorGround.walkFraction(map, 3.25f, 0, 0, 8), 0);
		assertEquals(new ShortPoint2D(3, 4), MayorGround.nearestLand(map, 3, 4));
		ShortPoint2D land = MayorGround.nearestLand(map, 4, 4);
		assertTrue(MayorGround.dry(map, land.x, land.y));
		assertEquals(1, land.getOnGridDistTo(4, 4));
	}

	@Test
	public void bestSpawnStandsClearOfTowerFootprintAndStacksOnOpenGround() {
		IPlayer p0 = new IPlayer.DummyPlayer((byte) 0);
		FirstPersonRendererProvider.setMayorPlayer(p0);
		BuildingVariant towerVariant = EBuildingType.TOWER.getVariant(ECivilisation.ROMAN);
		IBuilding tower = (IBuilding) Proxy.newProxyInstance(IBuilding.class.getClassLoader(),
				new Class<?>[]{IBuilding.class}, (proxy, method, args) -> {
					switch (method.getName()) {
						case "getObjectType": return EMapObjectType.BUILDING;
						case "getNextObject": return null;
						case "getPlayer": return p0;
						case "getBuildingVariant": return towerVariant;
						default: return null;
					}
				});
		IMapObject stack = (IMapObject) Proxy.newProxyInstance(IMapObject.class.getClassLoader(),
				new Class<?>[]{IMapObject.class}, (proxy, method, args) -> {
					switch (method.getName()) {
						case "getObjectType": return EMapObjectType.STACK_OBJECT;
						case "getNextObject": return null;
						default: return null;
					}
				});

		IGraphicsGrid map = (IGraphicsGrid) Proxy.newProxyInstance(IGraphicsGrid.class.getClassLoader(),
				new Class<?>[]{IGraphicsGrid.class}, (proxy, method, args) -> {
					switch (method.getName()) {
						case "getWidth":
						case "getHeight": return (short) 40;
						case "getVisibleLandscapeTypeAt": return GRASS;
						case "getPlayerAt": return p0;
						case "getMovableAt": return null;
						case "getVisibleMapObjectsAt": {
							int x = (int) args[0], y = (int) args[1];
							if (x == 20 && y == 20) return tower;
							if (x >= 17 && x <= 23 && y >= 24 && y <= 26) return stack;
							return null;
						}
						default: throw new AssertionError(method);
					}
				});

		ShortPoint2D spot = MayorGround.bestSpawn(map, 20, 20);
		assertNotNull(spot);
		assertTrue("Mayor should stand clear of tower center", spot.getOnGridDistTo(20, 20) >= 4);
		assertNull("Mayor tile must have no map object", map.getVisibleMapObjectsAt(spot.x, spot.y));
		assertTrue("Mayor should be near the settlement", spot.getOnGridDistTo(20, 20) <= 10);

		BufferedImage badge = ChatPanel.nameplate("Bürgermeister");
		assertTrue(badge.getWidth() > badge.getHeight());
		assertTrue(badge.getHeight() >= 24);
	}
}
