package jsettlers.graphics.map.firstperson;

import jsettlers.common.player.ECivilisation;
import jsettlers.common.player.IPlayer;
import jsettlers.common.position.ShortPoint2D;

/** Holder for the optional first-person renderer, set by the platform main module at startup. */
public final class FirstPersonRendererProvider {

	private static IFirstPersonRenderer renderer;
	private static IBird3DRenderer birdRenderer;

	// "Mayor" avatar: a pioneer figure the player can target by clicking him in bird view;
	// with phase 4 (glb3d) the camera then becomes his POV and WASD moves him through the village.
	// Position in FP tile coordinates (tile center = int tile + 0.5), NaN while not yet spawned.
	private static float mayorX = Float.NaN;
	private static float mayorY = Float.NaN;
	private static boolean mayorTargeted = false;
	private static byte mayorPlayerId = 0;
	private static ECivilisation mayorCivilisation = ECivilisation.ROMAN;
	private static volatile int attackCount = 0;
	private static volatile byte lastAttackerId = -1;
	private static volatile ShortPoint2D lastAttackPos = null;

	private FirstPersonRendererProvider() {
	}

	public static void setRenderer(IFirstPersonRenderer r) {
		renderer = r;
	}

	public static IFirstPersonRenderer getRenderer() {
		return renderer;
	}

	public static void setBirdRenderer(IBird3DRenderer r) {
		birdRenderer = r;
	}

	public static IBird3DRenderer getBirdRenderer() {
		return birdRenderer;
	}

	/** Aktueller Grafik-Modus (Phase 1–4): original / upscaled / glb / glb3d, siehe {@link GraphicsMode}. */
	public static GraphicsMode getGraphicsMode() {
		return GraphicsMode.current();
	}

	/** Phasen 3+4: Gebäude werden als echte GLB-3D-Modelle gezeichnet. */
	public static boolean isBird3DEnabled() {
		return birdRenderer != null && getGraphicsMode().usesGlbBuildings();
	}

	/** Phase 2: nur Gebäude als hochskalierte Banana-Sprites, alles andere original. */
	public static boolean isUpscaledEnabled() {
		return birdRenderer != null && getGraphicsMode() == GraphicsMode.UPSCALED;
	}

	/** Phase 4: 3D-Modus (First-Person) – GLB-Gebäude, Rest Original-Sprites als Billboards im 3D-Raum. */
	public static boolean isFirstPerson3DEnabled() {
		return birdRenderer != null && getGraphicsMode().isFirstPerson3D();
	}

	/** Der Bird/FP-Renderer ist in den Phasen 2–4 aktiv; in Phase 1 (Original) läuft das Originalspiel unverändert. */
	public static boolean isBirdRendererActive() {
		return birdRenderer != null && getGraphicsMode() != GraphicsMode.ORIGINAL;
	}

	/** True once the mayor avatar has been spawned (position != NaN). */
	public static boolean hasMayor() {
		return !Float.isNaN(mayorX) && !Float.isNaN(mayorY);
	}

	public static float getMayorX() {
		return mayorX;
	}

	public static float getMayorY() {
		return mayorY;
	}

	public static void setMayorPosition(float x, float y) {
		mayorX = x;
		mayorY = y;
	}

	/** True after the player clicked on the mayor in bird view ("anvisiert"). */
	public static boolean isMayorTargeted() {
		return mayorTargeted;
	}

	public static void setMayorTargeted(boolean targeted) {
		mayorTargeted = targeted;
	}

	public static void setMayorPlayer(IPlayer player) {
		if (player != null) {
			mayorPlayerId = player.getPlayerId();
			mayorCivilisation = player.getCivilisation() != null ? player.getCivilisation() : ECivilisation.ROMAN;
		}
	}

	public static byte getMayorPlayerId() {
		return mayorPlayerId;
	}

	public static ECivilisation getMayorCivilisation() {
		return mayorCivilisation;
	}

	public static void recordAttack(byte attackerId, ShortPoint2D pos) {
		lastAttackerId = attackerId;
		lastAttackPos = pos;
		attackCount++;
	}

	public static int getAttackCount() {
		return attackCount;
	}

	public static byte getLastAttackerId() {
		return lastAttackerId;
	}

	public static ShortPoint2D getLastAttackPos() {
		return lastAttackPos;
	}

	public static void resetCitySignals() {
		attackCount = 0;
		lastAttackerId = -1;
		lastAttackPos = null;
		mayorX = Float.NaN;
		mayorY = Float.NaN;
		mayorTargeted = false;
	}
}
