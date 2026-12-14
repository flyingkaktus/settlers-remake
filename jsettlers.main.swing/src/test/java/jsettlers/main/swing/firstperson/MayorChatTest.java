package jsettlers.main.swing.firstperson;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import jsettlers.common.movable.EMovableType;

import static org.junit.Assert.*;

public class MayorChatTest {
	@Rule public TemporaryFolder folder = new TemporaryFolder();

	@Test
	public void rolesAreStableAndLocalEditsSurviveRestart() throws Exception {
		Path file = folder.getRoot().toPath().resolve("city.sqlite");
		Map<Integer, CitizenProfiles> profiles = CitizenProfiles.load(file);
		assertEquals(4096, profiles.size());
		Set<String> names = new HashSet<>();
		for (int i = 0; i < profiles.size(); i++) {
			assertTrue(names.add(CitizenProfiles.forId(profiles, Integer.MIN_VALUE+i).name));
		}
		try (Connection db = DriverManager.getConnection("jdbc:sqlite:" + file)) {
			db.createStatement().executeUpdate("UPDATE citizen SET name='Dorothea Sturm', prompt='Mein eigener Text' WHERE id=23");
			db.createStatement().executeUpdate("UPDATE citizen SET prompt='Du bist neugierig.' WHERE id=73");
		}
		Map<Integer, CitizenProfiles> reloaded = CitizenProfiles.load(file);
		assertEquals("Ferdinand Sturm", reloaded.get(23).name);
		assertEquals("Mein eigener Text", reloaded.get(23).prompt);
		CitizenProfiles first = CitizenProfiles.forId(reloaded, Integer.MIN_VALUE);
		assertEquals(CitizenProfiles.forId(profiles, Integer.MIN_VALUE).name, first.name);
		assertEquals("Du bist neugierig.", first.prompt);
	}

	@Test
	public void keepTenCompleteRoundsInOrder() {
		List<String> history = new ArrayList<>();
		for (int i = 1; i <= 12; i++) MayorChat.remember(history, "Frage " + i, "Antwort " + i);
		assertEquals(20, history.size());
		for (int i = 0; i < 10; i++) {
			assertEquals("Frage " + (i+3), history.get(2*i));
			assertEquals("Antwort " + (i+3), history.get(2*i+1));
		}
	}

	@Test
	public void streetFocusRequiresLookingAtMoreDistantGroups() {
		assertTrue(Float.isFinite(MayorChat.streetRank(3, 2)));
		assertTrue(Float.isFinite(MayorChat.streetRank(4, 0)));
		assertTrue(Float.isFinite(MayorChat.streetRank(8, 0)));
		assertTrue(Float.isFinite(MayorChat.streetRank(5, 2.5f)));
		assertTrue(Float.isFinite(MayorChat.streetRank(8, 2.5f)));
		assertFalse(Float.isFinite(MayorChat.streetRank(8, 3.5f)));
		assertFalse(Float.isFinite(MayorChat.streetRank(10.01f, 0)));
		assertFalse(Float.isFinite(MayorChat.streetRank(-1, 0)));
		assertTrue(MayorChat.streetRank(3, 2) < MayorChat.streetRank(7, 0));
	}

	@Test
	public void conversationRequiresNearbyPersonInFront() {
		assertTrue(MayorChat.human(EMovableType.BAKER));
		assertFalse(MayorChat.human(EMovableType.WHITEFLAGGED_DONKEY));
		assertFalse(MayorChat.human(EMovableType.FERRY));
		assertFalse(Float.isFinite(MayorChat.rank(-1, 0)));
		assertFalse(Float.isFinite(MayorChat.rank(4, 0)));
		assertFalse(Float.isFinite(MayorChat.rank(2, 1)));
		assertTrue(MayorChat.rank(2, 0) < MayorChat.rank(1.9f, .5f));
	}

	@Test
	public void keepShortReplyAndCutLongOneAtSentenceBoundary() throws Exception {
		assertEquals("Gott zum Gruße!", CitizenDialogue.shorten(" Gott zum\nGruße! "));
		assertEquals("Es fehlt an Mehl.", CitizenDialogue.shorten("Es fehlt an Mehl. " + "Nun ".repeat(50)));
		assertTrue(CitizenDialogue.shorten("A".repeat(300)).length() <= 160);
	}
}
