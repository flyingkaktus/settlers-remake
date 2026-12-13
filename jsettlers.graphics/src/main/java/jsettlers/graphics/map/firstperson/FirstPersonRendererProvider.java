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
}
