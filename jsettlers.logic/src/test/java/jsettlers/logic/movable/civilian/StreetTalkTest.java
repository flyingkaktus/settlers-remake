package jsettlers.logic.movable.civilian;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.junit.Test;

import static org.junit.Assert.*;

public class StreetTalkTest {
	@Test
	public void sharedMemoriesSurviveReloadAndReversedSpeakerOrder() throws Exception {
		StreetTalk first = StreetTalk.begin(11, 22, 1000, 1);
		first.remember(11, "Wie geht es deiner Schwester?");
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
			out.writeObject(first);
		}
		StreetTalk later = StreetTalk.begin(22, 11, 50000, 2);
		try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
			later.history = ((StreetTalk) in.readObject()).history;
		}
		assertEquals(11, later.history().get(0).speaker);
		assertEquals("Wie geht es deiner Schwester?", later.history().get(0).text);
		for (int i = 0; i < 15; i++) later.remember(22, "Zeile " + i);
		assertEquals(12, later.history().size());
		assertEquals("Zeile 3", later.history().get(0).text);
	}

	@Test
	public void lengthIsRepeatableAndFriendsStayLonger() {
		int t = StreetTalk.TURN_MS;
		int extended = 0, friends = 0, full = 0;
		for (int start = 0; start < 50000; start += 50) {
			StreetTalk talk = StreetTalk.begin(11, 22, start, 1);
			StreetTalk replay = StreetTalk.begin(11, 22, start, 1);
			StreetTalk familiar = StreetTalk.begin(11, 22, start, 4);
			if (talk.active(start + 2 * t)) extended++;
			if (familiar.active(start + 2 * t)) friends++;
			if (talk.active(start + 4 * t)) full++;
			for (int i = 0; i < 6; i++) {
				int now = start + i * t;
				assertEquals(talk.active(now), replay.active(now));
				if (!talk.active(now)) continue;
				assertEquals(i, talk.turn(now));
				assertEquals(i % 2 == 0 ? 11 : 22, talk.speaker(now));
				assertTrue(talk.active(now + t - 1));
			}
			assertFalse(talk.active(start + 6 * t));
		}
		assertTrue(full > 0 && full < extended && extended < 500);
		assertTrue(friends > extended);
	}

	@Test
	public void jobDuringFifthLineEndsTheWholeConversation() {
		int t = StreetTalk.TURN_MS;
		for (int start = 0; start < 50000; start += 50) {
			StreetTalk talk = StreetTalk.begin(11, 22, start, 1);
			int now = start + 4 * t + 600;
			if (!talk.active(now)) continue;
			assertEquals(11, talk.speaker(now));
			talk.job(22, now);
			assertEquals(22, talk.speaker(now));
			assertTrue(talk.farewell());
			assertFalse(talk.active(now + 1450));
			return;
		}
		fail("Expected a six-line conversation");
	}

	@Test
	public void bothParticipantsGetOneTurn() {
		int t = StreetTalk.TURN_MS;
		StreetTalk talk = new StreetTalk(11, 22, 1000, 2);
		assertEquals(11, talk.speaker(1000 + t - 1));
		assertEquals(22, talk.speaker(1000 + t));
		assertEquals(11, talk.other(22));
		assertEquals(22, talk.other(11));
		assertFalse(talk.friends());
		assertTrue(new StreetTalk(11, 22, 1000, 3).friends());
		assertTrue(talk.active(1000 + 2 * t - 1));
		assertFalse(talk.active(1000 + 2 * t));
	}

	@Test
	public void firstJobGetsOneGoodbyeEvenIfBothReceiveWork() {
		StreetTalk talk = new StreetTalk(11, 22, 1000, 1);
		talk.job(22, 1200);
		assertTrue(talk.farewell());
		talk.job(11, 2200);
		assertEquals(22, talk.speaker(2300));
		assertTrue(talk.active(2649));
		assertFalse(talk.active(2650));
	}

	@Test
	public void lateJobLeavesTimeToReadButCannotRestartFinishedTalk() {
		int end = 1000 + 2 * StreetTalk.TURN_MS;
		StreetTalk talk = new StreetTalk(11, 22, 1000, 1);
		talk.job(11, end - 1);
		assertTrue(talk.active(end - 1 + 1449));
		assertFalse(talk.active(end - 1 + 1450));
		StreetTalk finished = new StreetTalk(11, 22, 1000, 1);
		finished.job(22, end);
		assertFalse(finished.active(end));
		assertFalse(finished.farewell());
	}

	@Test
	public void clearingTheRoadTakesPriority() {
		StreetTalk talk = new StreetTalk(11, 22, 1000, 1);
		talk.job(11, 3000);
		talk.interrupt(3200);
		assertFalse(talk.active(3200));
	}
}
