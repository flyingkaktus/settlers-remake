package jsettlers.logic.movable.civilian;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** One encounter shared by the two bearers, timed solely by the simulation clock. */
public final class StreetTalk implements Serializable {
	private static final long serialVersionUID = 1L;
	public final int first, second, start, meetings;
	public static final int TURN_MS = 10000;
	private final int totalTurns;
	private volatile int end;
	private int leaving;
	private volatile boolean farewell;
	History history;

	/** Shared only by this pair. Publish immutable snapshots for concurrent saves. */
	public static final class History implements Serializable {
		private static final long serialVersionUID = 1L;
		private volatile List<Utterance> lines = Collections.emptyList();

		private void append(Utterance line) {
			List<Utterance> previous = lines;
			List<Utterance> updated = new ArrayList<>(previous.subList(Math.max(0, previous.size() - 11), previous.size()));
			updated.add(line);
			lines = Collections.unmodifiableList(updated);
		}
	}

	public static final class Utterance implements Serializable {
		private static final long serialVersionUID = 1L;
		public final int speaker, start;
		public final String text;

		private Utterance(int speaker, int start, String text) {
			this.speaker = speaker;
			this.start = start;
			this.text = text;
		}
	}

	public List<Utterance> history() {
		return history == null ? Collections.emptyList() : history.lines;
	}

	public void remember(int speaker, String text) {
		if (history == null) history = new History();
		history.append(new Utterance(speaker, start, text));
	}

	StreetTalk(int first, int second, int start, int meetings) {
		this(first, second, start, meetings, 2);
	}

	private StreetTalk(int first, int second, int start, int meetings, int turns) {
		this.first = first;
		this.second = second;
		this.start = start;
		this.meetings = meetings;
		this.totalTurns = turns;
		end = start + turns * TURN_MS;
	}

	public static StreetTalk begin(int first, int second, int start, int meetings) {
		// All peers make the same choice without advancing the simulation RNG.
		int seed = first * 73856093 ^ second * 19349663 ^ start * 83492791 ^ meetings;
		int roll = Math.floorMod(seed ^ (seed >>> 16), 100);
		boolean friends = meetings >= 3;
		int turns = roll < (friends ? 12 : 5) ? 6 : roll < (friends ? 40 : 25) ? 4 : 2;
		return new StreetTalk(first, second, start, meetings, turns);
	}

	public int turns() { return totalTurns > 0 ? totalTurns : 2; }
	public int end() { return end; }
	public int other(int id) { return first == id ? second : first; }
	public boolean active(int now) { return now < end; }
	public boolean farewell() { return farewell; }
	public int turn(int now) { return Math.min(5, Math.max(0, (now - start) / TURN_MS)); }
	public int speaker(int now) { return farewell() ? leaving : turn(now) % 2 == 0 ? first : second; }
	public boolean friends() { return meetings >= 3; }

	void job(int id, int now) {
		if (!active(now) || farewell()) return;
		leaving = id;
		// Even a late assignment gets one readable farewell. A second job never prolongs it.
		end = now + 1450;
		farewell = true;
	}

	void interrupt(int now) { end = Math.min(end, now); }
}
