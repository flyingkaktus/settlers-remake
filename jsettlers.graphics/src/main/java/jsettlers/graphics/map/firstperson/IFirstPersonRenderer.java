package jsettlers.graphics.map.firstperson;

import go.graphics.GLDrawContext;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.graphics.map.MapDrawContext;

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
	void draw(GLDrawContext gl, IGraphicsGrid map, MapDrawContext context, int width, int height);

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
