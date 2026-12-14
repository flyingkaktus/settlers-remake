package jsettlers.main.swing.firstperson;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/**
 * Manages floating sky-bound speech bubbles that push each other upward and slowly fade out,
 * so consecutive lines and simultaneous conversations never overwrite each other.
 */
final class ChatStream {
	static final float BASE_LIFETIME_S = 33f;
	static final float CHAR_LIFETIME_S = 0.02f;
	static final float MAX_LIFETIME_S = 35f;
	static final float SOLID_HOLD_S = 6.5f;
	static final float FADE_IN_S = 0.24f;
	static final float RISE_SPEED_UNITS = 7.5f;
	static final float STACK_GAP_UNITS = 7.0f;
	static final float BASE_CLEARANCE_UNITS = 24.0f;
	static final float SPAWN_RISE_UNITS = 14.0f;
	static final float PUSH_RESPONSE = 16.0f;
	static final float DEPTH_RESPONSE = 6.5f;
	static final int MAX_BUBBLES = 18;

	@FunctionalInterface
	interface Projector {
		/** Project world (wx, wy, wz) to screen pixels in out[0]=x, out[1]=y. Returns false if behind camera. */
		boolean project(float wx, float wy, float wz, float[] out);
	}

	@FunctionalInterface
	interface Sizer {
		/** Return bubble display size in screen pixels: out[0]=w, out[1]=h. */
		void size(Bubble bubble, float[] out);
	}

	static final class StreetGroup {
		final int color;
		final int firstId;
		float x, y, firstX, firstY, secondX, secondY;
		boolean focused;
		boolean firstVisible = true, secondVisible = true;
		long latest;

		StreetGroup(int color, int firstId) {
			this.color = color;
			this.firstId = firstId;
		}
	}

	static final class Bubble {
		final long id;
		final Object group;
		final int speakerId;
		final int anchorId;
		final String speakerName;
		final String text;
		final boolean transientStatus;
		final float lifetime;
		float wx, wy, wz;
		float age;
		float focusAlpha = 1f;
		float liftUnits;
		float smoothDepth;
		int maxDepth;
		boolean pushed;
		boolean anchorFrozen;
		final SpeechAnchor anchor = new SpeechAnchor();

		Bubble(long id, Object group, int speakerId, int anchorId, String speakerName, String text,
				boolean transientStatus, float wx, float wy, float wz) {
			this.id = id;
			this.group = group;
			this.speakerId = speakerId;
			this.anchorId = anchorId;
			this.speakerName = speakerName;
			this.text = text;
			this.transientStatus = transientStatus;
			int len = text == null ? 0 : text.length();
			this.lifetime = transientStatus
					? Float.POSITIVE_INFINITY
					: group instanceof StreetGroup ? Math.min(MAX_LIFETIME_S, BASE_LIFETIME_S + len * CHAR_LIFETIME_S)
					: Math.min(22f, 20.5f + len * CHAR_LIFETIME_S);
			this.wx = wx;
			this.wy = wy;
			this.wz = wz;
		}

		int color() {
			return group instanceof StreetGroup ? ((StreetGroup) group).color : 0;
		}

		float fadeIn() {
			if (transientStatus || FADE_IN_S <= 0f) return 1f;
			return Math.min(1f, age / FADE_IN_S);
		}

		float timeAlpha() {
			if (transientStatus) return 1f;
			float remaining = lifetime - age;
			if (remaining <= 0f) return 0f;
			if (age <= SOLID_HOLD_S) return 1f;
			float fadeSpan = Math.max(1f, lifetime - SOLID_HOLD_S);
			float t = Math.max(0f, Math.min(1f, remaining / fadeSpan));
			return (float) Math.pow(t, 1.35);
		}

		static float stackAlpha(float depth) {
			if (depth <= 0f) return 1.00f;
			if (depth <= 1f) return 1.00f - 0.22f * depth;          // 2nd chat: 0.78 (22% faded)
			if (depth <= 2f) return 0.78f - 0.36f * (depth - 1f);   // 3rd chat: 0.42 (58% faded)
			if (depth <= 3f) return 0.42f - 0.32f * (depth - 2f);   // 4th chat: 0.10 (90% faded)
			if (depth <= 4f) return 0.10f * (1f - (depth - 3f));    // 5th chat: 0.00 (gone)
			return 0f;
		}
	}

	static final class Placement {
		final Bubble bubble;
		final float x, y, w, h;
		final float headX, headY;
		final float alpha;
		final float pointerAlpha;

		Placement(Bubble bubble, float x, float y, float w, float h, float headX, float headY,
				float alpha, float pointerAlpha) {
			this.bubble = bubble;
			this.x = x;
			this.y = y;
			this.w = w;
			this.h = h;
			this.headX = headX;
			this.headY = headY;
			this.alpha = alpha;
			this.pointerAlpha = pointerAlpha;
		}
	}

	private long nextId = 1L;
	private final List<Bubble> bubbles = new ArrayList<>();
	private Bubble transientBubble;

	synchronized Bubble push(Object group, int speakerId, int anchorId, String speakerName, String text,
			float wx, float wy, float wz) {
		if (text == null || text.isBlank()) return null;
		Bubble b = new Bubble(nextId++, group, speakerId, anchorId, speakerName, text, false, wx, wy, wz);
		if (group instanceof StreetGroup) ((StreetGroup) group).latest = b.id;
		bubbles.add(b);
		while (bubbles.size() > MAX_BUBBLES) {
			bubbles.remove(0);
		}
		return b;
	}

	synchronized void setTransient(Object group, int speakerId, String speakerName, String text,
			float wx, float wy, float wz) {
		if (transientBubble != null
				&& transientBubble.group == group
				&& transientBubble.speakerId == speakerId
				&& sameString(transientBubble.speakerName, speakerName)
				&& sameString(transientBubble.text, text)) {
			transientBubble.wx = wx;
			transientBubble.wy = wy;
			transientBubble.wz = wz;
			return;
		}
		transientBubble = new Bubble(nextId++, group, speakerId, speakerId, speakerName, text, true, wx, wy, wz);
	}

	synchronized void clearTransient() {
		transientBubble = null;
	}

	synchronized void updateAnchor(int citizenId, Object activeTalk, float wx, float wy, float wz) {
		for (Bubble b : bubbles) {
			if (b.anchorId != citizenId || b.anchorFrozen) continue;
			boolean keepFollowing = (activeTalk != null && b.group == activeTalk) || (!b.pushed && b.age < 2.2f);
			if (keepFollowing) {
				b.wx = wx;
				b.wy = wy;
				b.wz = wz;
			} else {
				b.anchorFrozen = true;
			}
		}
		if (transientBubble != null && transientBubble.anchorId == citizenId) {
			transientBubble.wx = wx;
			transientBubble.wy = wy;
			transientBubble.wz = wz;
		}
	}

	synchronized void advance(float dt, boolean paused) {
		if (paused) return;
		float step = Math.max(0f, Math.min(0.12f, dt));
		if (step <= 0f) return;
		Iterator<Bubble> it = bubbles.iterator();
		while (it.hasNext()) {
			Bubble b = it.next();
			b.age += step;
			if (b.group instanceof StreetGroup && !((StreetGroup) b.group).focused) {
				b.focusAlpha = Math.max(0f, b.focusAlpha - step / 1.4f);
			}
			b.liftUnits += RISE_SPEED_UNITS * step;
			if (b.focusAlpha <= 0f || b.age >= b.lifetime || b.smoothDepth >= 3.98f) {
				it.remove();
			}
		}
	}

	synchronized void clear() {
		bubbles.clear();
		transientBubble = null;
	}

	synchronized boolean isEmpty() {
		return bubbles.isEmpty() && transientBubble == null;
	}

	synchronized List<Bubble> activeBubbles() {
		List<Bubble> all = new ArrayList<>(bubbles.size() + (transientBubble != null ? 1 : 0));
		all.addAll(bubbles);
		if (transientBubble != null) all.add(transientBubble);
		return all;
	}

	/**
	 * Compute non-overlapping rising screen positions for all visible bubbles.
	 * Returned in draw order (oldest first, newest last).
	 */
	synchronized List<Placement> layout(int width, int height, float unit, float dt, long nanos,
			Projector projector, Sizer sizer) {
		if (bubbles.isEmpty() && transientBubble == null) return Collections.emptyList();
		float safeUnit = Math.max(0.25f, unit);
		float step = Math.max(0f, Math.min(0.12f, dt));
		float gap = STACK_GAP_UNITS * safeUnit;

		List<Bubble> ordered = activeBubbles(); // oldest -> newest
		List<Placement> placed = new ArrayList<>(ordered.size()); // built newest -> oldest
		float[] proj = new float[2];
		float[] dim = new float[2];

		for (int i = ordered.size() - 1; i >= 0; i--) {
			Bubble b = ordered.get(i);
			if (!projector.project(b.wx, b.wy, b.wz, proj)) continue;
			float rawHeadX = proj[0];
			float rawHeadY = proj[1];
			StreetGroup group = b.group instanceof StreetGroup ? (StreetGroup) b.group : null;
			float centerX = rawHeadX, centerY = rawHeadY;
			if (group != null && group.focused) {
				centerX = group.x * width;
				centerY = group.y * height;
				boolean first = b.speakerId == group.firstId;
				rawHeadX = (first ? group.firstX : group.secondX) * width;
				rawHeadY = (first ? group.firstY : group.secondY) * height;
			}

			sizer.size(b, dim);
			float w = dim[0];
			float h = dim[1];
			if (w <= 0f || h <= 0f) continue;

			// Allow bubbles to glide naturally off screen if the player turns away.
			if (rawHeadX < -w * 0.6f || rawHeadX > width + w * 0.6f) continue;

			b.anchor.follow(b.group, b.anchorId, centerX, centerY, safeUnit, nanos);
			float x = b.anchor.x;
			if (rawHeadX >= -w * 0.2f && rawHeadX <= width + w * 0.2f) {
				float margin = w * 0.5f + 6f * safeUnit;
				x = Math.max(margin, Math.min(width - margin, x));
			}

			float baseY = Math.min(b.anchor.y + BASE_CLEARANCE_UNITS * safeUnit, height - h - 30f * safeUnit);
			baseY = Math.max(6f * safeUnit, baseY);

			float spawnOffset = 0f;
			if (!b.transientStatus && b.age < FADE_IN_S) {
				float t = b.age / FADE_IN_S;
				float rem = 1f - t;
				spawnOffset = -SPAWN_RISE_UNITS * safeUnit * rem * rem;
			}

			float naturalY = baseY + b.liftUnits * safeUnit + spawnOffset;
			float requiredY = naturalY;
			boolean pushedByNewer = false;
			int stackBelow = 0;

			for (Placement newer : placed) {
				boolean sameGroup = b.group != null && b.group == newer.bubble.group;
				boolean horizOverlap = Math.abs(x - newer.x) < (w + newer.w) * 0.5f + 8f * safeUnit;
				if (!sameGroup && !horizOverlap) continue;
				if (sameGroup) {
					if (!newer.bubble.transientStatus) stackBelow++;
					float minAbove = newer.y + newer.h + gap;
					if (minAbove > requiredY) {
						requiredY = minAbove;
						pushedByNewer = true;
					}
				} else {
					// Only push an unrelated conversation's bubble up if it is already at/above the newer bubble,
					// so foreground settlers never vault over distant background conversations.
					boolean atOrAbove = naturalY + h * 0.5f >= newer.y + newer.h * 0.35f;
					boolean vertOverlap = atOrAbove
							&& naturalY < newer.y + newer.h + gap
							&& naturalY + h + gap > newer.y;
					if (vertOverlap) {
						if (!newer.bubble.transientStatus) stackBelow++;
						float minAbove = newer.y + newer.h + gap;
						if (minAbove > requiredY) {
							requiredY = minAbove;
							pushedByNewer = true;
						}
					}
				}
			}

			if (stackBelow > b.maxDepth) {
				b.maxDepth = stackBelow;
			}
			if (step > 0f) {
				float depthBlend = 1f - (float) Math.exp(-step * DEPTH_RESPONSE);
				b.smoothDepth += (b.maxDepth - b.smoothDepth) * depthBlend;
			} else {
				b.smoothDepth = b.maxDepth;
			}

			if (pushedByNewer) {
				b.pushed = true;
				b.anchorFrozen = true;
				float neededLift = Math.max(b.liftUnits, (requiredY - baseY - spawnOffset) / safeUnit);
				if (step > 0f && neededLift - b.liftUnits > 2f) {
					float blend = 1f - (float) Math.exp(-step * PUSH_RESPONSE);
					b.liftUnits += (neededLift - b.liftUnits) * blend;
				} else {
					b.liftUnits = neededLift;
				}
			}

			float y = baseY + b.liftUnits * safeUnit + spawnOffset;
			if (y > height + 36f * safeUnit) continue;

			float alpha = b.focusAlpha * b.fadeIn() * Math.min(b.timeAlpha(), Bubble.stackAlpha(b.smoothDepth));
			// Gently dissolve bubbles as they drift out of the top sky edge of the viewport.
			float topEdge = y + h;
			float skyFadeStart = height - 64f * safeUnit;
			if (topEdge > skyFadeStart) {
				float skyFade = Math.max(0f, Math.min(1f, (height + 24f * safeUnit - topEdge) / (88f * safeUnit)));
				alpha *= skyFade;
			}
			if (alpha <= 0.004f) continue;

			float pointerAlpha = 0f;
			// Movable IDs start at Integer.MIN_VALUE. Only the mayor's own text uses -1.
			if (b.speakerId != -1 && !b.pushed && (group == null || group.focused && group.latest == b.id
					&& (b.speakerId == group.firstId ? group.firstVisible : group.secondVisible))
					&& rawHeadX >= 0f && rawHeadX <= width
					&& rawHeadY >= 0f && rawHeadY <= height) {
				float distAboveHead = y - rawHeadY;
				if (group != null) {
					pointerAlpha = alpha;
				} else if (distAboveHead >= 2f * safeUnit && distAboveHead < 125f * safeUnit) {
					float distFade = Math.max(0f, Math.min(1f,
							1f - Math.max(0f, distAboveHead - 65f * safeUnit) / (60f * safeUnit)));
					pointerAlpha = alpha * distFade;
				}
			}

			placed.add(new Placement(b, Math.round(x), Math.round(y), w, h, rawHeadX, rawHeadY, alpha, pointerAlpha));
		}

		Collections.reverse(placed);
		return placed;
	}

	private static boolean sameString(String a, String b) {
		return a == null ? b == null : a.equals(b);
	}
}
