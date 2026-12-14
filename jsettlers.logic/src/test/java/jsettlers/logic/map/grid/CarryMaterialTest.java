package jsettlers.logic.map.grid;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;

import jsettlers.common.action.CarryMaterialAction;
import jsettlers.common.landscape.ELandscapeType;
import jsettlers.common.material.EMaterialType;
import jsettlers.common.position.ShortPoint2D;
import jsettlers.input.tasks.CarryMaterialTask;
import jsettlers.logic.constants.Constants;
import jsettlers.logic.map.grid.partition.manager.materials.offers.EOfferPriority;
import jsettlers.logic.map.grid.partition.manager.materials.offers.MaterialOffer;
import jsettlers.logic.player.PlayerSetting;
import jsettlers.network.client.task.packets.TaskPacket;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public class CarryMaterialTest {
	private static final byte PLAYER = 0;
	private static final EMaterialType TYPE = EMaterialType.COAL;
	private static final ShortPoint2D SOURCE = new ShortPoint2D(15, 15);
	private static final ShortPoint2D DEST = new ShortPoint2D(18, 19);
	private MainGrid grid;

	@Before
	public void setup() {
		grid = new MainGrid("carry", "carry", (short) 32, (short) 32, PlayerSetting.createDefaultSettings(PLAYER, (byte) 2));
		for (int y = 0; y < 32; y++) {
			for (int x = 0; x < 32; x++) grid.landscapeGrid.setLandscapeTypeAt(x, y, ELandscapeType.GRASS, false);
		}
		grid.landscapeGrid.generateBlockedPartitions();
		grid.partitionsGrid.changePlayerAt(SOURCE, PLAYER);
		grid.partitionsGrid.changePlayerAt(DEST, PLAYER);
		assertTrue(grid.movablePathfinderGrid.dropMaterial(SOURCE, TYPE, true, false));
	}

	private MaterialOffer offer(ShortPoint2D tile) {
		return grid.partitionsGrid.getPartitionAt(tile.x, tile.y).getMaterialOfferAt(tile, TYPE, EOfferPriority.OFFER_TO_ALL);
	}

	private int count(ShortPoint2D tile) {
		return grid.mapObjectsManager.getStackSize(tile.x, tile.y, TYPE);
	}

	private void carry(ShortPoint2D tile, boolean pickup) {
		grid.guiInputGrid.carryMaterial(PLAYER, new CarryMaterialAction(tile, TYPE, pickup));
	}

	private EMaterialType hand() {
		return grid.guiInputGrid.getPlayer(PLAYER).getCarriedMaterial();
	}

	@Test
	public void movesExactlyOneAndUpdatesOffers() {
		grid.movablePathfinderGrid.dropMaterial(SOURCE, TYPE, true, false);
		carry(SOURCE, true);
		carry(SOURCE, true);
		assertEquals(TYPE, hand());
		assertEquals(1, count(SOURCE));
		assertEquals(1, offer(SOURCE).getAvailable());
		carry(DEST, false);
		carry(DEST, false);
		assertEquals(EMaterialType.NO_MATERIAL, hand());
		assertEquals(1, count(DEST));
		assertEquals(1, offer(DEST).getAvailable());
		carry(DEST, true);
		assertEquals(0, count(DEST));
		assertFalse(grid.flagsGrid.isProtected(DEST.x, DEST.y));
		carry(SOURCE, false);
		assertEquals(2, count(SOURCE));
		assertEquals(2, offer(SOURCE).getAvailable());
	}

	@Test
	public void reservedMaterialCannotBeTaken() {
		offer(SOURCE).distributionAccepted();
		carry(SOURCE, true);
		assertEquals(EMaterialType.NO_MATERIAL, hand());
		assertEquals(1, count(SOURCE));
	}

	@Test
	public void blockedForeignOrFullTileKeepsItemInHand() {
		carry(SOURCE, true);
		carry(new ShortPoint2D(-1, 0), false);
		carry(new ShortPoint2D(17, 18), false);
		grid.flagsGrid.setBlockedAndProtected(DEST.x, DEST.y, true);
		carry(DEST, false);
		assertEquals(0, count(DEST));
		assertEquals(TYPE, hand());
		grid.flagsGrid.setBlockedAndProtected(DEST.x, DEST.y, false);
		for (int i = 0; i < Constants.STACK_SIZE; i++) grid.movablePathfinderGrid.dropMaterial(DEST, TYPE, true, false);
		carry(DEST, false);
		assertEquals(TYPE, hand());
		assertEquals(Constants.STACK_SIZE, count(DEST));
	}

	@Test
	public void taskPreservesTileAndMaterial() throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		new CarryMaterialTask(PLAYER, new CarryMaterialAction(DEST, TYPE, false)).serialize(new DataOutputStream(bytes));
		CarryMaterialTask decoded = (CarryMaterialTask) TaskPacket.DEFAULT_DESERIALIZER.deserialize(null,
				new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));
		assertEquals(PLAYER, decoded.getPlayerId());
		assertEquals(DEST, decoded.getAction().getPosition());
		assertEquals(TYPE, decoded.getAction().material);
		assertFalse(decoded.getAction().pickup);
	}
}
