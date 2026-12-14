package jsettlers.main.swing.firstperson;

import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.material.EMaterialType;
import jsettlers.common.movable.EMovableAction;
import jsettlers.common.movable.EMovableType;
import jsettlers.common.movable.IGraphicsMovable;
import jsettlers.common.player.IInGamePlayer;
import jsettlers.common.statistics.IGameTimeProvider;
import jsettlers.graphics.localization.Labels;
import jsettlers.logic.movable.MovableManager;
import jsettlers.logic.movable.civilian.BearerMovable;
import jsettlers.logic.movable.civilian.StreetTalk;

/** Only the local mayor has a conversation. No dialogue mutates the simulation. */
final class MayorChat {
	private static final int MEMORY_ROUNDS = 10;
	private static final float LOOK_SLOPE = (float) Math.tan(Math.toRadians(20));
	private final Map<StreetTalk, ChatStream.StreetGroup> groups = new WeakHashMap<>();
	private int nextColor;
	private StreetTalk focus;
	private long quietUntil, nearQuietUntil, nextGreeting;
	private static final float NEAR = 6f;
	private boolean heardLine;
	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "Bürgerdialog");
		t.setDaemon(true);
		return t;
	});
	private final Map<Integer, CitizenProfiles> citizens = new HashMap<>();
	private final Map<Integer, List<String>> histories = new HashMap<>();
	private final Map<Integer, Object> mayorGroups = new HashMap<>();
	private final Map<Integer, CitizenProfiles> profiles;
	private final ChatStream stream = new ChatStream();
	private Target nearby;
	private Target speaker;
	private String draft;
	private boolean opening, pending;

	private final IGameTimeProvider clock;
	private final CityState cityState = new CityState();
	private final StreetDialogue streetDialogue;
	private CityState.Context cityContext = CityState.Context.EMPTY;
	private int now, greetingEnd, greetingId;
	private boolean mayor;
	private String greeting, context = "";

	MayorChat(Path database, IGameTimeProvider clock, IInGamePlayer player) {
		this(database, clock, player, new StreetDialogue());
	}

	MayorChat(Path database, IGameTimeProvider clock, IInGamePlayer player, StreetDialogue streetDialogue) {
		this.clock = clock;
		this.streetDialogue = streetDialogue;
		if (player != null) cityContext = cityState.update(clock.getGameTime(), player, null);
		profiles = CitizenProfiles.load(database);
		for (IGraphicsMovable citizen : MovableManager.getAllMovables()) {
			if (human(citizen.getMovableType())) profile(citizen.getID());
		}
	}

	private CitizenProfiles profile(int id) {
		return citizens.computeIfAbsent(id, key -> CitizenProfiles.forId(profiles, key));
	}

	private Object mayorGroup(int citizenId) {
		return mayorGroups.computeIfAbsent(citizenId, ignored -> new Object());
	}

	static boolean human(EMovableType type) {
		return !type.isShip() && type != EMovableType.DONKEY && type != EMovableType.WHITEFLAGGED_DONKEY;
	}

	static float rank(float ahead, float side) {
		if (ahead < .3f || Math.abs(side) > .42f * ahead || ahead * ahead + side * side > 3.5f * 3.5f)
			return Float.POSITIVE_INFINITY;
		return ahead + Math.abs(side) * 3;
	}

	static final class Target {
		final int id;
		final String work;
		final CitizenProfiles profile;
		final float x, y;
		final float wx, wy, wz;
		final boolean resting;
		final StreetTalk talk;

		Target(IGraphicsMovable mv, CitizenProfiles profile, float x, float y, float wx, float wy, float wz) {
			id = mv.getID();
			talk = mv instanceof BearerMovable ? ((BearerMovable) mv).conversation() : null;
			resting = talk == null && mv.getAction() == EMovableAction.NO_ACTION && mv.getMaterial() == EMaterialType.NO_MATERIAL;
			this.profile = profile;
			this.x = x;
			this.y = y;
			this.wx = wx;
			this.wy = wy;
			this.wz = wz;
			EMaterialType material = mv.getMaterial();
			work = "Dein Beruf ist " + Labels.getName(mv.getMovableType()) + "."
					+ (material == null || material == EMaterialType.NO_MATERIAL ? "" : " Du trägst " + Labels.getName(material, false) + ".");
		}
	}

	static float streetRank(float ahead, float side) {
		float distance = (float) Math.hypot(ahead, side);
		if (ahead <= 0 || distance > 10 || distance > NEAR && Math.abs(side) > ahead * LOOK_SLOPE)
			return Float.POSITIVE_INFINITY;
		return distance + 2f * Math.abs(side) / distance + (distance > NEAR ? 3f : 0f);
	}

	private static final class VisibleTalk {
		final ChatStream.StreetGroup group;
		float score = Float.POSITIVE_INFINITY;
		Target first, second;
		boolean near;

		VisibleTalk(ChatStream.StreetGroup group) {
			this.group = group;
		}

		void position() {
			Target a = first != null ? first : second;
			Target b = second != null ? second : first;
			group.firstX = a.x;
			group.firstY = a.y;
			group.secondX = b.x;
			group.secondY = b.y;
			group.x = (a.x + b.x) * .5f;
			group.y = Math.max(a.y, b.y);
			group.firstVisible = first != null;
			group.secondVisible = second != null;
			if (!near && (first == null || second == null)) score = Float.POSITIVE_INFINITY;
		}
	}

	private float best;
	private Target candidate, tracked;
	private final Map<Integer, Target> visibleCitizens = new HashMap<>();
	private final Map<StreetTalk, VisibleTalk> visibleTalks = new IdentityHashMap<>();

	// Called on the renderer thread, using the same interpolated position as the sprite.
	void beginFrame(boolean mayor, IInGamePlayer player) {
		beginFrame(mayor, player, null);
	}

	void beginFrame(boolean mayor, IInGamePlayer player, IGraphicsGrid map) {
		this.mayor = mayor;
		now = clock.getGameTime();
		cityContext = cityState.update(now, player, map);
		best = Float.POSITIVE_INFINITY;
		candidate = tracked = null;
		visibleCitizens.clear();
		visibleTalks.clear();
	}

	synchronized void see(IGraphicsMovable mv, float ahead, float side, float x, float y, float wx, float wy, float wz) {
		if (!human(mv.getMovableType())) return;
		int id = mv.getID();
		StreetTalk talk = mv instanceof BearerMovable ? ((BearerMovable) mv).conversation() : null;
		stream.updateAnchor(id, talk != null && talk.active(now) ? talk : null, wx, wy, wz);

		float distance = ahead * ahead + side * side;
		boolean inHearingRange = distance <= 12 * 12 && y < .94f && ahead > 0;
		float score = mayor ? rank(ahead, side) : Float.POSITIVE_INFINITY;
		// Prefer the existing F target while it is still within the interaction cone.
		if (nearby != null && nearby.id == id) score *= .72f;
		boolean following = speaker != null && speaker.id == id;

		boolean needTarget = following || inHearingRange || score < best;
		if (!needTarget) return;
		Target target = new Target(mv, profile(id), x, y, wx, wy, wz);
		if (inHearingRange || following) visibleCitizens.put(id, target);
		if (talk != null && talk.active(now) && inHearingRange) {
			VisibleTalk vt = visibleTalks.computeIfAbsent(talk, key -> new VisibleTalk(
					groups.computeIfAbsent(key, k -> new ChatStream.StreetGroup(nextColor++ % 3, k.first))));
			if (id == talk.first) vt.first = target;
			else vt.second = target;
			vt.near |= distance <= NEAR * NEAR;
			vt.score = Math.min(vt.score, streetRank(ahead, side));
		}
		if (following) tracked = target;
		if (score < best) {
			best = score;
			candidate = target;
		}
	}

	synchronized void resetView() {
		nearby = null;
		greeting = null;
		long nanos = System.nanoTime();
		releaseFocus(nanos);
		nextGreeting = Math.max(nextGreeting, nanos + TimeUnit.MILLISECONDS.toNanos(3500));
		draft = null;
		opening = false;
		speaker = null;
		pending = false;
		stream.clear();
		streetDialogue.resetView();
	}

	synchronized boolean typing() { return draft != null; }

	synchronized boolean key(KeyEvent event) {
		int code = event.getKeyCode();
		if (draft == null) {
			if (code == KeyEvent.VK_ESCAPE && speaker != null && !pending) {
				speaker = null;
				stream.clearTransient();
				return true;
			}
			if (event.getID() != KeyEvent.KEY_PRESSED || code != KeyEvent.VK_F || nearby == null || pending
					|| event.isControlDown() || event.isAltDown()) return false;
			speaker = nearby;
			draft = "";
			opening = true;
			return true;
		}
		if (event.getID() == KeyEvent.KEY_RELEASED && code == KeyEvent.VK_F) opening = false;
		if (event.getID() == KeyEvent.KEY_TYPED && !opening) {
			char c = event.getKeyChar();
			if (!Character.isISOControl(c) && c != KeyEvent.CHAR_UNDEFINED && draft.length() < 180) draft += c;
		}
		if (event.getID() == KeyEvent.KEY_PRESSED) {
			if (code == KeyEvent.VK_ESCAPE) {
				draft = null;
				speaker = null;
				stream.clearTransient();
			} else if (code == KeyEvent.VK_BACK_SPACE && !draft.isEmpty()) {
				draft = draft.substring(0, draft.offsetByCodePoints(draft.length(), -1));
			} else if (code == KeyEvent.VK_ENTER && !draft.isBlank()) {
				send(speaker, draft.strip());
				draft = null;
			}
		}
		return true;
	}

	static void remember(List<String> history, String question, String reply) {
		history.add(question);
		history.add(reply);
		if (history.size() > 2 * MEMORY_ROUNDS) history.subList(0, 2).clear();
	}

	private void send(Target person, String question) {
		pending = true;
		Object group = mayorGroup(person.id);
		Target live = visibleCitizens.getOrDefault(person.id, person);
		// Let the mayor's own question float upward so the reply stacks right underneath it.
		stream.push(group, -1, person.id, "Bürgermeister", question, live.wx, live.wy, live.wz);
		stream.setTransient(group, person.id, person.profile.name, "…", live.wx, live.wy, live.wz);

		String setting = person.work + context;
		CityState.Context snapshotCity = cityContext;
		List<String> history = histories.computeIfAbsent(person.id, ignored -> new ArrayList<>());
		WORKER.execute(() -> {
			String reply;
			boolean online = false;
			try {
				reply = CitizenDialogue.answer(person.profile, setting, snapshotCity, history, question);
				online = true;
			} catch (IOException | RuntimeException | InterruptedException e) {
				if (e instanceof InterruptedException) Thread.currentThread().interrupt();
				System.err.println("[Bürger] OpenRouter nicht erreichbar (" + (e instanceof IOException && e.getMessage() != null
						&& e.getMessage().matches("HTTP [0-9]{3}") ? e.getMessage() : e.getClass().getSimpleName()) + ").");
				reply = "Verzeiht, ich muss weiter. Sprecht mich später noch einmal an.";
			}
			synchronized (this) {
				if (online) remember(history, question, reply);
				pending = false;
				if (speaker == person) {
					Target anchor = visibleCitizens.getOrDefault(person.id, person);
					stream.clearTransient();
					stream.push(group, person.id, person.id, person.profile.name, reply, anchor.wx, anchor.wy, anchor.wz);
					speaker = null;
				}
			}
		});
	}

	static final class Overlay {
		final ChatStream stream;
		final boolean paused;
		final String input, hint;
		final List<ChatStream.StreetGroup> groups;

		Overlay(ChatStream stream, boolean paused, String input, String hint, List<ChatStream.StreetGroup> groups) {
			this.groups = groups;
			this.stream = stream;
			this.paused = paused;
			this.input = input;
			this.hint = hint;
		}
	}

	synchronized Overlay finishFrame() {
		nearby = candidate;
		boolean paused = clock.isGamePausing();
		if (draft == null) context = "";

		if (candidate != null && candidate.talk != null && candidate.talk.active(now)) {
			StreetTalk talk = candidate.talk;
			String other = profile(talk.other(candidate.id)).name;
			context += " Du sprichst gerade mit " + (talk.friends() ? "deinem Freund " : "deinem Bekannten ") + other + ".";
			if (talk.farewell()) context += " Die Arbeit ruft.";
		}

		long nanos = System.nanoTime();
		List<ChatStream.StreetGroup> markers = new ArrayList<>();
		for (VisibleTalk vt : visibleTalks.values()) vt.position();
		if (!paused) updateFocus(nanos);
		VisibleTalk active = visibleTalks.get(focus);
		if (active != null && (active.group.focused || streetDialogue.isPending(focus))) {
			markers.add(active.group);
		}

		// Mayor greetings enter the same floating sky stream so they never erase or get erased by street talks.
		StreetDialogue.GreetingResult arrivedGreeting = streetDialogue.pollGreeting();
		boolean canGreet = mayor && !paused && speaker == null && focus == null && nanos >= quietUntil;
		if (arrivedGreeting != null && canGreet) {
			Target greeter = visibleCitizens.get(arrivedGreeting.citizenId);
			if (greeter != null && greeter.resting) {
				greetingId = arrivedGreeting.citizenId;
				greeting = arrivedGreeting.text;
				greetingEnd = now + 8000;
				nextGreeting = nanos + TimeUnit.SECONDS.toNanos(90);
				quietUntil = nanos + TimeUnit.SECONDS.toNanos(15);
				nearQuietUntil = nanos + TimeUnit.SECONDS.toNanos(3);
				stream.push(null, greeter.id, greeter.id, greeter.profile.name, greeting,
						greeter.wx, greeter.wy, greeter.wz);
			}
		} else if (canGreet && candidate != null && candidate.y < .94f && candidate.resting
				&& nanos >= nextGreeting && !streetDialogue.isGreetingPending()) {
			if (streetDialogue.requestGreeting(candidate.id, candidate.profile, candidate.work, cityContext)) {
				nextGreeting = nanos + TimeUnit.SECONDS.toNanos(10);
			}
		}
		if (greeting != null && now < greetingEnd && candidate != null && candidate.id == greetingId) {
			context += " Du hast dem Bürgermeister soeben gesagt: " + greeting;
		}

		// Show compact typing / thinking indicator right over the citizen the mayor is addressing.
		if (speaker != null) {
			Target live = tracked != null ? tracked : speaker;
			Object group = mayorGroup(speaker.id);
			if (pending) {
				stream.setTransient(group, speaker.id, speaker.profile.name, "…", live.wx, live.wy, live.wz);
			} else if (draft != null) {
				stream.setTransient(group, speaker.id, null, speaker.profile.name, live.wx, live.wy, live.wz);
			}
		} else {
			stream.clearTransient();
		}

		String hint = (draft == null && candidate != null) ? "F  ·  " + candidate.profile.name : null;
		if (markers.isEmpty() && stream.isEmpty() && draft == null && hint == null) return null;
		return new Overlay(stream, paused, draft, hint, markers);
	}

	private void releaseFocus(long nanos) {
		if (focus == null) return;
		groups.get(focus).focused = false;
		if (heardLine) {
			nearQuietUntil = nanos + TimeUnit.SECONDS.toNanos(2);
			quietUntil = nanos + TimeUnit.SECONDS.toNanos(ThreadLocalRandom.current().nextInt(15, 26));
		}
		focus = null;
		heardLine = false;
	}

	private void updateFocus(long nanos) {
		VisibleTalk current = visibleTalks.get(focus);
		if (speaker != null || current == null || !Float.isFinite(current.score) || streetDialogue.shouldRelease(focus, nanos)) {
			releaseFocus(nanos);
		}
		if (speaker != null) return;
		if (focus == null) {
			float bestScore = Float.POSITIVE_INFINITY;
			for (Map.Entry<StreetTalk, VisibleTalk> entry : visibleTalks.entrySet()) {
				StreetTalk talk = entry.getKey();
				VisibleTalk visible = entry.getValue();
				float score = visible.score;
				if (nanos < (visible.near ? nearQuietUntil : quietUntil)
						|| score >= bestScore || !streetDialogue.canJoin(talk, now)) continue;
				focus = talk;
				bestScore = score;
			}
		}
		if (focus == null) return;
		VisibleTalk vt = visibleTalks.get(focus);
		if (!streetDialogue.isReady(focus)) {
			// Street encounters are between idle bearers. One can be just outside the viewport.
			streetDialogue.request(focus, profile(focus.first), profile(focus.second),
					vt.first == null ? "Du bist Träger." : vt.first.work,
					vt.second == null ? "Du bist Träger." : vt.second.work, cityContext, now);
			if (!heardLine && !streetDialogue.isPending(focus) && !streetDialogue.isReady(focus)) releaseFocus(nanos);
			return;
		}
		StreetDialogue.Line line = streetDialogue.nextLine(focus, now, nanos);
		if (line == null) return;
		Target a = vt.first != null ? vt.first : vt.second;
		Target b = vt.second != null ? vt.second : vt.first;
		String name = profile(line.speaker).name;
		vt.group.focused = true;
		heardLine = true;
		stream.push(vt.group, line.speaker, -1, name, line.text,
				(a.wx + b.wx) * .5f, Math.max(a.wy, b.wy),
				(a.wz + b.wz) * .5f);
		streetDialogue.lineShown(focus, line, nanos);
		if (candidate != null && candidate.talk == focus) {
			context += " Gerade sagte " + name + ": " + line.text;
		}
	}
}
