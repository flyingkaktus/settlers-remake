package jsettlers.graphics.map.firstperson;

/** Holder for the optional first-person renderer, set by the platform main module at startup. */
public final class FirstPersonRendererProvider {

	private static IFirstPersonRenderer renderer;
	private static IBird3DRenderer birdRenderer;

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

	/** Bird-view 3D buildings are only active with -Djsettlers.bird3d=true and a platform renderer. */
	public static boolean isBird3DEnabled() {
		return birdRenderer != null && Boolean.getBoolean("jsettlers.bird3d");
	}
}
