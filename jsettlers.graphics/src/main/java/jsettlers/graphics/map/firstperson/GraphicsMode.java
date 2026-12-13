package jsettlers.graphics.map.firstperson;

/**
 * Grafik-Modus beim Spielstart (System-Property {@code jsettlers.graphics.mode}), per F8
 * zyklisch durchgeschaltet (Phase 1–4):
 * <ul>
 *   <li>{@link #ORIGINAL} (Phase 1, Default) – originale Standardgrafiken, kein 3D.</li>
 *   <li>{@link #UPSCALED} (Phase 2) – nur Gebäude als hochskalierte Banana-Sprites (V2), alles andere original.</li>
 *   <li>{@link #GLB} (Phase 3) – Gebäude als GLB-3D-Modelle (Vogelperspektive), alles andere original.</li>
 *   <li>{@link #GLB3D} (Phase 4) – 3D-Modus (First-Person): Gebäude als GLB-Modelle, alles andere
 *       sind die originalen 2D-Sprites als Billboards im 3D-Raum.</li>
 * </ul>
 * Legacy: {@code -Djsettlers.bird3d=true} wird als GLB (Phase 3, Vogelperspektive) interpretiert.
 */
public enum GraphicsMode {
	ORIGINAL,
	UPSCALED,
	GLB,
	GLB3D;

	public static GraphicsMode current() {
		String mode = System.getProperty("jsettlers.graphics.mode", "").trim().toLowerCase(java.util.Locale.ROOT);
		switch (mode) {
			case "upscaled":
			case "upscale":
			case "sprites":
				return UPSCALED;
			case "glb":
				return GLB;
			case "glb3d":
			case "3d":
			case "firstperson":
			case "fp":
				return GLB3D;
			case "original":
			case "normal":
				return ORIGINAL;
			default:
				return Boolean.getBoolean("jsettlers.bird3d") ? GLB : ORIGINAL;
		}
	}

	/** Gebäude werden als GLB-Modelle gezeichnet (Phasen 3 und 4). */
	public boolean usesGlbBuildings() {
		return this == GLB || this == GLB3D;
	}

	/** Phase 4: First-Person-3D-Ansicht mit GLB-Gebäuden und Original-Sprite-Billboards. */
	public boolean isFirstPerson3D() {
		return this == GLB3D;
	}
}
