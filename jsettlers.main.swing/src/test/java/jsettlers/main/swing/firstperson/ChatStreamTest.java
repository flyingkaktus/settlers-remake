package jsettlers.main.swing.firstperson;

import java.awt.image.BufferedImage;
import java.util.List;

import org.junit.Test;

import static org.junit.Assert.*;

public class ChatStreamTest {
	private static final ChatStream.Projector FIXED_PROJECTOR = (wx, wy, wz, out) -> {
		out[0] = wx;
		out[1] = wy;
		return true;
	};

	private static final ChatStream.Sizer FIXED_SIZER = (b, out) -> {
		out[0] = 240f;
		out[1] = 44f;
	};

	@Test
	public void mutualConversationPushesOlderBubbleUpwardInsteadOfOverwriting() {
		ChatStream stream = new ChatStream();
		Object talk = new Object();

		stream.push(talk, 1, 1, "Heinrich Baumann", "Riechst du das frische Brot vom Bäcker?", 450f, 220f, 0f);
		long nanos = 1_000_000_000L;
		for (int i = 0; i < 120; i++) {
			stream.advance(0.05f, false);
			nanos += 50_000_000L;
			stream.layout(1000, 720, 1f, 0.05f, nanos, FIXED_PROJECTOR, FIXED_SIZER);
		}

		// Partner replies after 6 seconds; first line must stay alive and get pushed above the reply.
		stream.push(talk, 2, 2, "Konrad Weber", "Ja, mein Magen knurrt schon seit dem Morgen.", 520f, 220f, 0f);
		List<ChatStream.Placement> placed = List.of();
		for (int i = 0; i < 20; i++) {
			stream.advance(0.05f, false);
			nanos += 50_000_000L;
			placed = stream.layout(1000, 720, 1f, 0.05f, nanos, FIXED_PROJECTOR, FIXED_SIZER);
		}

		assertEquals(2, placed.size());
		// Draw order is oldest first, newest last.
		ChatStream.Placement first = placed.get(0);
		ChatStream.Placement second = placed.get(1);
		assertEquals("Heinrich Baumann", first.bubble.speakerName);
		assertEquals("Konrad Weber", second.bubble.speakerName);
		assertTrue("Older bubble must sit strictly above newer bubble", first.y >= second.y + second.h + ChatStream.STACK_GAP_UNITS - 1.5f);
		assertEquals("Pushed older bubble should detach its pointer", 0f, first.pointerAlpha, 0.001f);
		assertTrue("Newest active bubble should keep its pointer", second.pointerAlpha > 0.5f);
		assertTrue("Second bubble in stack should still be clearly readable", first.alpha >= 0.70f && first.alpha <= 0.85f);
		assertEquals(1f, second.alpha, 0.01f);
	}

	@Test
	public void fourthChatInARowIsNinetyPercentFaded() {
		ChatStream stream = new ChatStream();
		ChatStream.StreetGroup talk = new ChatStream.StreetGroup(1, Integer.MIN_VALUE);
		talk.focused = true;
		talk.x = .5f;
		talk.y = .25f;
		talk.firstX = .4f;
		talk.secondX = .6f;
		talk.firstY = talk.secondY = .25f;
		long nanos = 1_000_000_000L;

		String[] lines = {
			"Guten Morgen, Nachbar!",
			"Guten Morgen! Wie läuft die Arbeit?",
			"Das Holz stapelt sich am Sägewerk.",
			"Dann pack ich nachher gern mit an."
		};
		List<ChatStream.Placement> placed = List.of();
		for (int turn = 0; turn < 4; turn++) {
			stream.push(talk, Integer.MIN_VALUE + turn % 2, -1,
					turn % 2 == 0 ? "Heinrich" : "Konrad", lines[turn], 500f, 180f, 0f);
			int ticks = turn < 3 ? 180 : 20; // 9s between replies, 1s settle after 4th message
			for (int i = 0; i < ticks; i++) {
				stream.advance(0.05f, false);
				nanos += 50_000_000L;
				placed = stream.layout(1000, 720, 1f, 0.05f, nanos, FIXED_PROJECTOR, FIXED_SIZER);
			}
		}

		assertEquals(4, placed.size());
		// Oldest (4th in a row, top of sky stack) must already be ~90% faded (alpha <= 0.12).
		ChatStream.Placement oldest = placed.get(0);
		ChatStream.Placement third = placed.get(1);
		ChatStream.Placement second = placed.get(2);
		ChatStream.Placement newest = placed.get(3);
		assertTrue("4th chat in a row must be ~90% faded (alpha <= 0.12), was " + oldest.alpha,
				oldest.alpha > 0.01f && oldest.alpha <= 0.12f);
		assertTrue("Opacity should decrease strictly upward into the sky",
				oldest.alpha < third.alpha && third.alpha < second.alpha && second.alpha < newest.alpha);
		assertEquals(1f, newest.alpha, 0.02f);
		assertEquals(500f, newest.x, 1f);
		assertEquals(600f, newest.headX, 1f);
		assertTrue(newest.pointerAlpha > 0);
		assertEquals(0f, second.pointerAlpha, 0f);
		assertEquals(1, newest.bubble.color());
		talk.secondVisible = false;
		placed = stream.layout(1000, 720, 1f, 0.05f, nanos, FIXED_PROJECTOR, FIXED_SIZER);
		assertEquals(0f, placed.get(3).pointerAlpha, 0f);
		talk.focused = false;
		for (int i = 0; i < 15; i++) stream.advance(.1f, false);
		assertTrue(stream.isEmpty());
	}

	@Test
	public void bubblesRiseIntoTheSkyAndFadeOutSlowly() {
		ChatStream stream = new ChatStream();
		ChatStream.Bubble b = stream.push(null, 7, 7, "Wilhelm Weber", "Ein schöner Morgen für die Ernte.", 500f, 200f, 0f);
		assertTrue("Lifetime should be comfortably readable (~20s)", b.lifetime >= 20.0f);

		long nanos = 1_000_000_000L;
		for (int i = 0; i < 5; i++) stream.advance(0.1f, false);
		List<ChatStream.Placement> early = stream.layout(1000, 720, 1f, 0.05f, nanos, FIXED_PROJECTOR, FIXED_SIZER);
		assertEquals(1, early.size());
		float earlyY = early.get(0).y;
		assertEquals(1f, early.get(0).alpha, 0.01f);

		// Advance to ~14s -> clearly higher in the sky and noticeably translucent.
		while (b.age < 14.0f) {
			stream.advance(0.1f, false);
			nanos += 100_000_000L;
		}
		List<ChatStream.Placement> fading = stream.layout(1000, 720, 1f, 0.05f, nanos, FIXED_PROJECTOR, FIXED_SIZER);
		assertEquals(1, fading.size());
		assertTrue("Bubble should have floated noticeably upward into the sky", fading.get(0).y > earlyY + 80f);
		assertTrue("Bubble should gradually become translucent before disappearing", fading.get(0).alpha > 0.10f && fading.get(0).alpha < 0.70f);

		// Advance past lifetime -> pruned cleanly.
		for (int i = 0; i < 100; i++) stream.advance(0.1f, false);
		assertTrue(stream.isEmpty());
	}

	@Test
	public void independentOverlappingConversationsDoNotCoverEachOther() {
		ChatStream stream = new ChatStream();
		stream.push(new Object(), 1, 1, "Burchard", "Das Holz stapelt sich.", 500f, 250f, 0f);
		stream.push(new Object(), 2, 2, "Rainer", "Die Mühle dreht sich gut.", 510f, 250f, 0f);

		long nanos = 1_000_000_000L;
		List<ChatStream.Placement> placed = List.of();
		for (int i = 0; i < 20; i++) {
			stream.advance(0.05f, false);
			nanos += 50_000_000L;
			placed = stream.layout(1000, 720, 1f, 0.05f, nanos, FIXED_PROJECTOR, FIXED_SIZER);
		}
		assertEquals(2, placed.size());
		assertTrue(placed.get(0).y >= placed.get(1).y + placed.get(1).h + ChatStream.STACK_GAP_UNITS - 1.5f);
	}

	@Test
	public void pauseFreezesBubbleDriftAndAging() {
		ChatStream stream = new ChatStream();
		ChatStream.Bubble b = stream.push(null, 3, 3, "Otto", "Halt ein!", 400f, 240f, 0f);
		stream.advance(1.0f, false);
		float ageBefore = b.age;
		float liftBefore = b.liftUnits;
		stream.advance(2.0f, true);
		assertEquals(ageBefore, b.age, 0f);
		assertEquals(liftBefore, b.liftUnits, 0f);
	}

	@Test
	public void chatPanelRendersCompactBubbleWithEdgeNameplate() {
		BufferedImage withName = ChatPanel.paint("Wilhelm Weber", "Warst du heut schon auf dem Markt?", false);
		BufferedImage hint = ChatPanel.paint("F  ·  Wilhelm Weber", false);
		BufferedImage editor = ChatPanel.paint("Wie geht es Euch?", true);

		assertTrue("Speech bubble should be compact and narrower than old 848px cap", withName.getWidth() <= 640);
		assertTrue("Speech bubble should fit rim nameplate + text cleanly", withName.getHeight() >= 60 && withName.getHeight() <= 140);
		assertTrue("Hint should be sleek", hint.getHeight() <= 70);
		assertTrue("Editor should be smaller than before", editor.getWidth() <= 1000);

		// Top-left rim area where the speaker nameplate sits must contain painted opaque pixels.
		int opaqueTagPixels = 0;
		for (int y = 2; y < 14; y++) {
			for (int x = 18; x < 120 && x < withName.getWidth(); x++) {
				if (((withName.getRGB(x, y) >>> 24) & 0xFF) > 200) opaqueTagPixels++;
			}
		}
		assertTrue("Expected rim nameplate pixels near top-left edge", opaqueTagPixels > 100);
	}
}
