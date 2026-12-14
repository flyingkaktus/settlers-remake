package jsettlers.main.swing.firstperson;

import java.util.HashSet;
import java.util.Set;

import jsettlers.logic.movable.civilian.StreetTalk;
import org.junit.Test;
import static org.junit.Assert.*;

public class StreetLinesTest {
	@Test
	public void everySubjectHasDistinctFollowUpsIncludingFriendsAndNews() {
		Set<String> openings = new HashSet<>();
		for (int meetings : new int[]{1, 3}) {
			for (int start = 0; start < 1000000; start += 50) {
				StreetTalk talk = StreetTalk.begin(11, 22, start, meetings);
				if (!talk.active(start + 4 * StreetTalk.TURN_MS)) continue;
				openings.add(StreetLines.line(talk, start, null, "Bruno"));
				checkLines(talk, null);
				for (CityNews.Topic topic : CityNews.Topic.values()) checkLines(talk, topic);
			}
		}
		assertTrue(openings.size() >= 17);
	}

	private void checkLines(StreetTalk talk, CityNews.Topic topic) {
		Set<String> lines = new HashSet<>();
		for (int i = 0; i < 6; i++) {
			String line = StreetLines.line(talk, talk.start + i * StreetTalk.TURN_MS, topic, "Bruno");
			assertFalse(line.isBlank());
			assertTrue(lines.add(line));
		}
	}
}
