package jsettlers.main.swing.firstperson;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

final class WorldShader {
	private WorldShader() {}

	static String source(String name) {
		try (InputStream stream = WorldShader.class.getResourceAsStream(name)) {
			if (stream == null) throw new IllegalStateException("Missing shader " + name);
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException("Reading shader " + name, e);
		}
	}
}
