package jsettlers.main.swing.firstperson;

/** Follow a conversation in screen space. Only the pointer tracks every animation frame. */
final class SpeechAnchor {
	private Object conversation;
	private int speaker;
	private long last;
	private boolean below;
	float x, y;

	void reset() {
		last = 0;
		conversation = null;
	}

	void follow(Object talk, int id, float headX, float headY, float unit, long nanos) {
		boolean same = talk != null ? talk == conversation : conversation == null && speaker == id;
		float dt = (nanos - last) * 1e-9f;
		if (last == 0 || !same || dt > .3f) {
			below = false;
			x = headX;
			y = headY;
		} else {
			float amount = 1 - (float)Math.exp(-dt * 9);
			x = approach(x, headX, 5*unit, 85*unit, amount);
			y = approach(y, headY, 5*unit, 12*unit, amount);
		}
		last = nanos;
		speaker = id;
		conversation = talk;
	}

	boolean placeBelow(float clearance, float unit) {
		// Once flipped, require extra room before moving back above the head.
		below = clearance < (below ? 54 : 18) * unit;
		return below;
	}

	private static float approach(float value, float goal, float slack, float limit, float amount) {
		float delta = goal - value;
		float move = Math.max(0, Math.abs(delta) - slack) * amount;
		return value + Math.copySign(Math.max(move, Math.abs(delta) - limit), delta);
	}
}
