package jsettlers.graphics.map.firstperson;

import go.graphics.GLDrawContext;
import jsettlers.common.action.CarryMaterialAction;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.position.ShortPoint2D;
import jsettlers.common.player.IInGamePlayer;
import jsettlers.graphics.map.MapDrawContext;
import jsettlers.graphics.map.draw.Background;

/**
 * Optional experimental first-person view used by {@link jsettlers.graphics.map.MapContent}
 * when toggled with F9. Implementations are provided by platform modules (e.g. the
 * LWJGL-based desktop renderer in go.graphics.swing); the graphics module itself stays
 * platform agnostic.
 */
public interface IFirstPersonRenderer {

	/**
	 * Draws the first-person view for the current map state. Called instead of the normal
	 * bird's-eye rendering while first-person mode is active. The game state behind
	 * {@code map} keeps running unchanged.
	 */
	void draw(GLDrawContext gl, IGraphicsGrid map, MapDrawContext context, Background background, int width, int height, boolean entering, IInGamePlayer player);

	/** Optional tile under the wheel pointer for the next camera entry. */
	void prepareEntry(ShortPoint2D focus);

	/** Start a smooth exit back to the map view; returns false to switch immediately. */
	default boolean requestExit(boolean refreshMapFrame) {
		return false;
	}

	/** Reverse an active exit transition smoothly back into first-person view. */
	default boolean resumeEntry() {
		return false;
	}

	/** True while smoothly transitioning back toward the map view. */
	default boolean isExiting() {
		return false;
	}

	/** Cancel any active camera transition (used by direct mode switches such as F8/F9). */
	default void cancelTransition() {
	}

	/** Transition progress in [0, 1]: 0 matches the 2D map viewport, 1 is settled POV. */
	default float transitionProgress() {
		return 1f;
	}

	/** Returns true once when a smooth exit transition finishes reaching the map view. */
	default boolean consumeExitFinished() {
		return false;
	}

	/** Null until the player has moved, so a quick round trip preserves the map framing. */
	ShortPoint2D walkedTo();

	boolean isTyping();

	/** Immutable target of the last rendered frame, if any. */
	CarryMaterialAction carryTarget();

	/**
	 * Handles a key press (same key codes as GOKeyEvent) in first-person mode.
	 *
	 * @return true if the key was consumed (movement/look keys), false to let MapContent
	 *         process it as a normal game key.
	 */
	boolean handleKey(String keyCode);

	/**
	 * Handles a key release (key-up), e.g. to stop held-key movement started in {@link #handleKey}.
	 *
	 * @return true if consumed, false to let MapContent process it as a normal game key.
	 */
	default boolean onKeyReleased(String keyCode) {
		return false;
	}

	/** Mouse movement notification (absolute window coordinates) for look-around. */
	void onMouseMoved(float x, float y);
}
