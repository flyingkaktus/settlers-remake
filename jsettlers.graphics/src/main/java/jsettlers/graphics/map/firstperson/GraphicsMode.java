package jsettlers.graphics.map.firstperson;

/**
 * Grafik-Modus beim Spielstart (System-Property {@code jsettlers.graphics.mode}):
 * <ul>
 *   <li>{@link #ORIGINAL} (Default) – originale 2D-Grafiken aus den Spieldaten, kein 3D.</li>
 *   <li>{@link #UPSCALED} – hochskalierte Banana-Sprites als 3D-Sprites (Figuren/Items/Gebäude-Billboards).</li>
 *   <li>{@link #GLB} – echte GLB-Modelle für Gebäude (und Eisen/Kohle), Figuren/Items als hochskalierte 3D-Sprites.</li>
 * </ul>
 * Legacy: {@code -Djsettlers.bird3d=true} wird als GLB interpretiert.
 */
public enum GraphicsMode {
	ORIGINAL,
	UPSCALED,
	GLB;

	public static GraphicsMode current() {
		String mode = System.getProperty("jsettlers.graphics.mode", "").trim().toLowerCase(java.util.Locale.ROOT);
		switch (mode) {
			case "upscaled":
			case "upscale":
			case "sprites":
				return UPSCALED;
			case "glb":
			case "3d":
				return GLB;
			case "original":
			case "normal":
				return ORIGINAL;
			default:
				return Boolean.getBoolean("jsettlers.bird3d") ? GLB : ORIGINAL;
		}
	}
}
