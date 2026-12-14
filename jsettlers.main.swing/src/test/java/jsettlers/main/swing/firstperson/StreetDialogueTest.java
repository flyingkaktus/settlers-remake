package jsettlers.main.swing.firstperson;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

import jsettlers.logic.movable.civilian.StreetTalk;
import org.junit.Test;

import static org.junit.Assert.*;

public class StreetDialogueTest {
	private static final AbstractExecutorService INLINE = new AbstractExecutorService() {
		@Override public void shutdown() {}
		@Override public List<Runnable> shutdownNow() { return List.of(); }
		@Override public boolean isShutdown() { return false; }
		@Override public boolean isTerminated() { return false; }
		@Override public boolean awaitTermination(long timeout, TimeUnit unit) { return true; }
		@Override public void execute(Runnable command) { command.run(); }
	};

	private static CitizenProfiles profile(int id) {
		return CitizenProfiles.forId(Map.of(), id);
	}

	@Test
	public void alternatesPrivateProfilesAndOnlyRemembersDisplayedSpeech() {
		List<String> roles = new ArrayList<>();
		List<String> prompts = new ArrayList<>();
		StreetDialogue dialogue = new StreetDialogue((sys, user) -> {
			roles.add(sys);
			prompts.add(user);
			return prompts.size() == 1 ? "1: A: „Ist dein Dach schon dicht?“\nB: Erfunden!"
					: "Ja, seit gestern.";
		}, INLINE);
		StreetTalk talk = StreetTalk.begin(10, 20, 1000, 1);
		CitizenProfiles first = profile(10), second = profile(20);
		dialogue.request(talk, first, second, "Beruf A", "Beruf B", null, talk.start);
		assertTrue(roles.get(0).contains(first.prompt));
		assertFalse(roles.get(0).contains(second.prompt));
		long visibleAt = TimeUnit.SECONDS.toNanos(10);
		StreetDialogue.Line opener = dialogue.nextLine(talk, talk.start, visibleAt);
		assertEquals(talk.first, opener.speaker);
		assertEquals("Ist dein Dach schon dicht?", opener.text);
		dialogue.request(talk, first, second, "Beruf A", "Beruf B", null, talk.start + 200);
		assertEquals(1, prompts.size());
		assertTrue(talk.history().isEmpty());

		dialogue.lineShown(talk, opener, visibleAt);
		dialogue.lineShown(talk, opener, visibleAt);
		assertEquals(1, talk.history().size());
		dialogue.request(talk, first, second, "Beruf A", "Beruf B", null, talk.start + 300);
		assertEquals(2, prompts.size());
		assertTrue(roles.get(1).contains(second.prompt));
		assertTrue(roles.get(1).contains("Beruf B"));
		assertFalse(roles.get(1).contains(first.prompt));
		assertTrue(prompts.get(1).contains(first.name + ": " + opener.text));
		assertFalse(prompts.get(1).contains("Erfunden"));
		assertNull(dialogue.nextLine(talk, talk.start + 5000, visibleAt + TimeUnit.SECONDS.toNanos(7) - 1));
		long replyAt = visibleAt + TimeUnit.SECONDS.toNanos(10);
		StreetDialogue.Line reply = dialogue.nextLine(talk, talk.start + 10000, replyAt);
		assertEquals(talk.second, reply.speaker);
		assertEquals("Ja, seit gestern.", reply.text);
		assertEquals(1, talk.history().size());
		dialogue.lineShown(talk, reply, replyAt);
		assertEquals(2, talk.history().size());

		StreetTalk unrelated = StreetTalk.begin(10, 30, 40000, 1);
		dialogue.request(unrelated, first, profile(30), "Beruf A", "Beruf C", null, unrelated.start);
		assertFalse(prompts.get(2).contains(opener.text));
	}

	@Test
	public void joinsLateAndKeepsPreparedLineUntilEncounterEnds() {
		StreetDialogue dialogue = new StreetDialogue((sys, user) -> "Guten Morgen, Nachbar!", INLINE);
		StreetTalk talk = StreetTalk.begin(1, 2, 1000, 1);
		assertFalse(dialogue.canJoin(talk, talk.end() - 1000));
		assertTrue(dialogue.canJoin(talk, talk.end() - 4000));
		dialogue.request(talk, profile(1), profile(2), "Träger", "Träger", null, talk.end() - 4000);
		assertTrue(dialogue.canJoin(talk, talk.end() - 1000));
		assertNotNull(dialogue.nextLine(talk, talk.end() - 1000, 0));
		assertFalse(dialogue.canJoin(talk, talk.end()));
	}

	@Test
	public void neverShowsCannedFallbackOnFailureAndBacksOffOnRateLimit() {
		int[] calls = {0};
		StreetDialogue dialogue = new StreetDialogue((sys, user) -> {
			calls[0]++;
			throw new IOException("HTTP 429");
		}, INLINE);

		StreetTalk talk1 = StreetTalk.begin(1, 2, 1000, 1);
		dialogue.request(talk1, profile(1), profile(2), "Träger", "Träger", null, 1000);
		assertFalse(dialogue.isReady(talk1));
		assertNull(dialogue.nextLine(talk1, 1000, 0L));
		assertEquals(1, calls[0]);

		// Second talk immediately after 429 should skip HTTP call and stay silent rather than showing canned lines.
		StreetTalk talk2 = StreetTalk.begin(3, 4, 2000, 1);
		dialogue.request(talk2, profile(3), profile(4), "Träger", "Träger", null, 2000);
		assertFalse(dialogue.isReady(talk2));
		assertNull(dialogue.nextLine(talk2, 2000, 0L));
		assertEquals(1, calls[0]);
	}

	@Test
	public void generatesAiMayorGreetingOnTheFly() {
		StreetDialogue dialogue = new StreetDialogue((sys, user) -> "„Herr Bürgermeister, der Brunnen knarrt heut gewaltig!“", INLINE);
		assertTrue(dialogue.requestGreeting(42, profile(42), "Dein Beruf ist Träger.", null));
		StreetDialogue.GreetingResult result = dialogue.pollGreeting();
		assertNotNull(result);
		assertTrue(result.online);
		assertEquals(42, result.citizenId);
		assertEquals("Herr Bürgermeister, der Brunnen knarrt heut gewaltig!", result.text);
		assertNull(dialogue.pollGreeting());
	}

	@Test
	public void elevatesAttackContextWhileKeepingPeacefulCityStateAsBackground() {
		List<String> prompts = new ArrayList<>();
		StreetDialogue dialogue = new StreetDialogue((sys, user) -> {
			prompts.add(user);
			return "Passt auf an den Toren!";
		}, INLINE);

		CityState.Context peace = new CityState.Context(
				CityState.WarPhase.PEACE, null, "In der Stadt herrscht Frieden. Die Stadt wächst stetig.");
		StreetTalk peacefulTalk = StreetTalk.begin(1, 2, 1000, 1);
		dialogue.request(peacefulTalk, profile(1), profile(2), "Träger", "Träger", peace, 1000);
		assertTrue(prompts.get(0).contains("muss nicht im Fokus stehen"));
		assertTrue(prompts.get(0).contains("Die Stadt wächst stetig."));

		CityState.Context attack = new CityState.Context(
				CityState.WarPhase.UNDER_ATTACK, CityNews.Topic.ATTACK,
				"AKUTER ANGRIFF: Unsere Stadt wird gerade angegriffen! Feindliche Soldaten stehen auf unserem Gebiet.");
		StreetTalk warTalk = StreetTalk.begin(3, 4, 2000, 1);
		dialogue.request(warTalk, profile(3), profile(4), "Träger", "Träger", attack, 2000);
		assertTrue(prompts.get(1).contains("Aktuelle Ausnahmelage"));
		assertTrue(prompts.get(1).contains("laufende Angriff"));
		assertFalse(prompts.get(1).contains("muss nicht im Fokus stehen"));

		assertTrue(dialogue.requestGreeting(5, profile(5), "Dein Beruf ist Träger.", attack));
		assertTrue(prompts.get(2).contains("AUSNAHMEZUSTAND"));
		assertTrue(prompts.get(2).contains("besorgt, warnend"));

		String mayorSystemPeace = CitizenDialogue.systemPrompt(profile(6), "Dein Beruf ist Bäcker.", peace);
		assertTrue(mayorSystemPeace.contains("allgemeines Hintergrundwissen"));
		assertTrue(mayorSystemPeace.contains("Die Stadt wächst stetig."));

		String mayorSystemAttack = CitizenDialogue.systemPrompt(profile(6), "Dein Beruf ist Bäcker.", attack);
		assertTrue(mayorSystemAttack.contains("AUSNAHMEZUSTAND"));
		assertTrue(mayorSystemAttack.contains("AKUTER ANGRIFF"));
	}
}
