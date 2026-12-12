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

	/** Aktueller Grafik-Modus: original (Default) / upscaled / glb, siehe {@link GraphicsMode}. */
	public static GraphicsMode getGraphicsMode() {
		return GraphicsMode.current();
	}

	/** GLB-Modus: Gebäude (und Eisen/Kohle) werden als echte 3D-Modelle gezeichnet. */
	public static boolean isBird3DEnabled() {
		return birdRenderer != null && getGraphicsMode() == GraphicsMode.GLB;
	}

	/** Upscaled-Modus: hochskalierte Sprites statt GLB-Gebäuden. */
	public static boolean isUpscaledEnabled() {
		return birdRenderer != null && getGraphicsMode() == GraphicsMode.UPSCALED;
	}

	/** Der Bird/FP-Renderer ist in den Modi upscaled und glb aktiv; im Original-Modus läuft das Originalspiel unverändert. */
	public static boolean isBirdRendererActive() {
		return birdRenderer != null && getGraphicsMode() != GraphicsMode.ORIGINAL;
	}
}
