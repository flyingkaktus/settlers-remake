package jsettlers.main.swing.firstperson;

import org.junit.Test;
import static org.junit.Assert.*;

public class SpeechAnchorTest {
	@Test
	public void smallChangesNearTheScreenEdgeDoNotFlipTheBubble() {
		SpeechAnchor a = new SpeechAnchor();
		assertFalse(a.placeBelow(25, 1));
		assertTrue(a.placeBelow(15, 1));
		assertTrue(a.placeBelow(25, 1));
		assertFalse(a.placeBelow(60, 1));
	}

	@Test
	public void smallHeadMovementsDoNotMoveTheText() {
		SpeechAnchor a = new SpeechAnchor();
		a.follow(null, 1, 200, 300, 1, 1_000_000_000L);
		a.follow(null, 1, 203, 296, 1, 1_016_000_000L);
		assertEquals(200, a.x, 0);
		assertEquals(300, a.y, 0);
	}

	@Test
	public void followPartnerSmoothlyButDoNotSweepAcrossUnrelatedPeople() {
		SpeechAnchor a = new SpeechAnchor();
		Object talk = new Object();
		a.follow(talk, 1, 200, 300, 1, 1_000_000_000L);
		a.follow(talk, 2, 280, 310, 1, 1_016_000_000L);
		assertTrue(a.x > 200 && a.x < 225);
		a.follow(new Object(), 3, 900, 500, 1, 1_032_000_000L);
		assertEquals(900, a.x, 0);
		assertEquals(500, a.y, 0);
	}

	@Test
	public void lagIsBoundedAndResetsAfterLeavingView() {
		SpeechAnchor a = new SpeechAnchor();
		a.follow(null, 1, 200, 300, 1, 1_000_000_000L);
		a.follow(null, 1, 500, 600, 1, 1_016_000_000L);
		assertTrue(a.x >= 415 && a.y >= 588);
		a.follow(null, 1, 450, 480, 1, 2_000_000_000L);
		assertEquals(450, a.x, 0);
		assertEquals(480, a.y, 0);
	}
}
