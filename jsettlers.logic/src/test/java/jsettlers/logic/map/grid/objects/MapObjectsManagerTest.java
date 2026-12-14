package jsettlers.logic.map.grid.objects;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicInteger;

import jsettlers.common.landscape.ELandscapeType;
import jsettlers.common.landscape.EResourceType;
import jsettlers.common.mapobject.EMapObjectType;
import jsettlers.common.material.ESearchType;
import jsettlers.common.position.ShortPoint2D;
import jsettlers.logic.constants.MatchConstants;
import jsettlers.logic.objects.arrow.ArrowObject;
import jsettlers.logic.player.Player;
import jsettlers.network.synchronic.timer.NetworkTimer;

import org.junit.Before;
import org.junit.Test;

public class MapObjectsManagerTest {
	private NetworkTimer clock;
	private ObjectsGrid objectsGrid;
	private AtomicInteger arrowHits;
	private boolean failFirstArrowHit;
	private MapObjectsManager manager;

	@Before
	public void setup() {
		clock = new NetworkTimer(true);
		MatchConstants.init(clock, 0L);
		objectsGrid = new ObjectsGrid((short) 16, (short) 16);
		arrowHits = new AtomicInteger();
		failFirstArrowHit = false;

		IMapObjectsManagerGrid grid = new IMapObjectsManagerGrid() {
			private static final long serialVersionUID = 1L;

			@Override
			public AbstractHexMapObject getMapObject(int x, int y, EMapObjectType mapObjectType) {
				return objectsGrid.getMapObjectAt(x, y, mapObjectType);
			}

			@Override
			public void setLandscape(int x, int y, ELandscapeType landscapeType) {
				assertTrue("Out of bounds setLandscape(" + x + "," + y + ")", isInBounds(x, y));
			}

			@Override
			public void addMapObject(int x, int y, AbstractHexMapObject mapObject) {
				objectsGrid.addMapObjectAt(x, y, mapObject);
			}

			@Override
			public boolean isBlocked(int x, int y) {
				return false;
			}

			@Override
			public void setBlocked(int x, int y, boolean blocked) {
			}

			@Override
			public boolean isProtected(int x, int y) {
				return false;
			}

			@Override
			public void setProtected(int x, int y, boolean protect) {
			}

			@Override
			public boolean removeMapObject(int x, int y, AbstractHexMapObject mapObject) {
				return objectsGrid.removeMapObject(x, y, mapObject);
			}

			@Override
			public short getWidth() {
				return 16;
			}

			@Override
			public short getHeight() {
				return 16;
			}

			@Override
			public boolean isInBounds(int x, int y) {
				return x >= 0 && y >= 0 && x < 16 && y < 16;
			}

			@Override
			public EResourceType getResourceTypeAt(int x, int y) {
				return EResourceType.NOTHING;
			}

			@Override
			public byte getResourceAmountAt(int x, int y) {
				return 0;
			}

			@Override
			public boolean isBuildingAreaAt(short x, short y) {
				return false;
			}

			@Override
			public boolean hasMapObjectType(int x, int y, EMapObjectType... mapObjectTypes) {
				assertTrue("Out of bounds hasMapObjectType(" + x + "," + y + ")", isInBounds(x, y));
				return objectsGrid.hasMapObjectType(x, y, mapObjectTypes);
			}

			@Override
			public void spawnDonkey(ShortPoint2D position, Player player) {
			}

			@Override
			public void hitWithArrowAt(ArrowObject arrow) {
				if (failFirstArrowHit) {
					failFirstArrowHit = false;
					throw new NullPointerException("Simulated event failure");
				}
				arrowHits.incrementAndGet();
				manager.removeMapObject(arrow.getTargetX(), arrow.getTargetY(), arrow);
			}
		};

		manager = new MapObjectsManager(grid);
	}

	@Test
	public void exceptionInSingleEventDoesNotKillManager() {
		ShortPoint2D shooter = new ShortPoint2D(2, 2);
		ShortPoint2D target1 = new ShortPoint2D(10, 2);
		ShortPoint2D target2 = new ShortPoint2D(11, 2);
		ShortPoint2D ghostPos = new ShortPoint2D(5, 5);

		failFirstArrowHit = true;
		manager.addArrowObject(target1, shooter, null, 5f);
		manager.addArrowObject(target2, shooter, null, 5f);
		manager.addSelfDeletingMapObject(ghostPos, EMapObjectType.GHOST, 1.0f, null);

		clock.setTime(500);
		assertEquals(100, manager.timerEvent());
		assertEquals("Second arrow should still deal its hit after first arrow threw", 1, arrowHits.get());
		assertNull("Hit arrow should be removed", objectsGrid.getMapObjectAt(target2.x, target2.y, EMapObjectType.ARROW));

		clock.setTime(2000);
		assertEquals(100, manager.timerEvent());
		assertNull("Ghost should be removed after duration", objectsGrid.getMapObjectAt(ghostPos.x, ghostPos.y, EMapObjectType.GHOST));

		clock.setTime(200_000);
		assertEquals(100, manager.timerEvent());
		assertNull("Missed/failed arrow should decompose cleanly", objectsGrid.getMapObjectAt(target1.x, target1.y, EMapObjectType.ARROW));
	}

	@Test
	public void cornAtMapBorderDoesNotThrowOnRemoval() {
		ShortPoint2D corner = new ShortPoint2D(0, 0);
		assertTrue(manager.executeSearchType(corner, ESearchType.PLANTABLE_CORN, 1f));
		clock.setTime(20 * 60 * 1000);
		assertEquals(100, manager.timerEvent());
		assertNull(objectsGrid.getMapObjectAt(0, 0, EMapObjectType.CORN_DEAD));
	}
}
