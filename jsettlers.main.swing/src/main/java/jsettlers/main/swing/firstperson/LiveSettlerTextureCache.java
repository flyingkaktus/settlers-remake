package jsettlers.main.swing.firstperson;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.IdentityHashMap;
import java.util.Map;

import org.lwjgl.BufferUtils;

import go.graphics.ImageData;
import jsettlers.graphics.image.Image;
import jsettlers.graphics.image.SettlerImage;
import jsettlers.graphics.image.SingleImage;

/**
 * Uploads live {@link SettlerImage} frames from {@code SettlerImageMap} to OpenGL textures
 * while preserving the torso brightness mask in the same format as {@code SettlerImage} /
 * {@code unified.frag}:
 * <ul>
 *   <li>Transparent pixel: {@code (0, 0, 0, 0)}</li>
 *   <li>Torso mask pixel: {@code (255, 0, brightness, 0)} — tinted with {@code uTorsoColor} in shader</li>
 *   <li>Base sprite pixel: {@code (R, G, B, A)} with {@code A > 0}</li>
 * </ul>
 */
final class LiveSettlerTextureCache {

	static final class Entry {
		final int texture;
		final int width;
		final int height;
		final int left, top;

		Entry(int texture, int width, int height, int left, int top) {
			this.texture = texture;
			this.width = width;
			this.height = height;
			this.left = left;
			this.top = top;
		}
	}

	private final Map<SingleImage, Entry> cache = new IdentityHashMap<>();

	Entry get(Image image) {
		if (!(image instanceof SingleImage)) {
			return null;
		}
		SingleImage img = (SingleImage) image;
		if (img.getWidth() <= 0 || img.getHeight() <= 0) {
			return null;
		}
		Entry cached = cache.get(img);
		if (cached != null) {
			return cached;
		}

		ImageData baseData = img.getData();
		if (baseData == null) {
			return null;
		}

		int minX = img.getOffsetX();
		int minY = img.getOffsetY();
		int maxX = minX + img.getWidth();
		int maxY = minY + img.getHeight();
		float scaleX = baseData.getWidth() / (float) img.getWidth();
		float scaleY = baseData.getHeight() / (float) img.getHeight();

		SingleImage torso = null;
		ImageData torsoData = null;
		if (img instanceof SettlerImage) {
			SingleImage candidate = ((SettlerImage) img).getTorso();
			if (candidate != null && candidate.getWidth() > 0 && candidate.getHeight() > 0) {
				torso = candidate;
				torsoData = torso.getData();
				if (torsoData != null) {
					scaleX = Math.max(scaleX, torsoData.getWidth() / (float) torso.getWidth());
					scaleY = Math.max(scaleY, torsoData.getHeight() / (float) torso.getHeight());
					minX = Math.min(minX, torso.getOffsetX());
					minY = Math.min(minY, torso.getOffsetY());
					maxX = Math.max(maxX, torso.getOffsetX() + torso.getWidth());
					maxY = Math.max(maxY, torso.getOffsetY() + torso.getHeight());
				} else {
					torso = null;
				}
			}
		}

		int logicalW = maxX - minX;
		int logicalH = maxY - minY;
		if (logicalW <= 0 || logicalH <= 0) {
			return null;
		}

		int texW = Math.max(1, (int) (logicalW * scaleX));
		int texH = Math.max(1, (int) (logicalH * scaleY));
		ByteBuffer px = BufferUtils.createByteBuffer(texW * texH * 4);

		if (torso != null) {
			int tdW = Math.max(1, (int) (torso.getWidth() * scaleX));
			int tdH = Math.max(1, (int) (torso.getHeight() * scaleY));
			ImageData scaledTorso = torsoData.convert(tdW, tdH);
			IntBuffer tb = scaledTorso.getReadData32();
			int toffX = (int) ((torso.getOffsetX() - minX) * scaleX);
			int toffY = (int) ((torso.getOffsetY() - minY) * scaleY);
			for (int y = 0; y < tdH; y++) {
				int dy = toffY + y;
				if (dy < 0 || dy >= texH) continue;
				int row = y * tdW;
				for (int x = 0; x < tdW; x++) {
					int val = tb.get(row + x);
					if (val == 0) continue;
					int dx = toffX + x;
					if (dx < 0 || dx >= texW) continue;
					int off = (dy * texW + dx) * 4;
					px.put(off, (byte) 0xFF);
					px.put(off + 1, (byte) 0);
					px.put(off + 2, (byte) ((val >>> 8) & 0xFF));
					px.put(off + 3, (byte) 0);
				}
			}
		}

		int dW = Math.max(1, (int) (img.getWidth() * scaleX));
		int dH = Math.max(1, (int) (img.getHeight() * scaleY));
		ImageData scaledBase = baseData.convert(dW, dH);
		IntBuffer bb = scaledBase.getReadData32();
		int soffX = (int) ((img.getOffsetX() - minX) * scaleX);
		int soffY = (int) ((img.getOffsetY() - minY) * scaleY);
		for (int y = 0; y < dH; y++) {
			int dy = soffY + y;
			if (dy < 0 || dy >= texH) continue;
			int row = y * dW;
			for (int x = 0; x < dW; x++) {
				int val = bb.get(row + x);
				int a = val & 0xFF;
				if (val == 0 || a == 0) continue;
				int dx = soffX + x;
				if (dx < 0 || dx >= texW) continue;
				int off = (dy * texW + dx) * 4;
				px.put(off, (byte) ((val >>> 24) & 0xFF));
				px.put(off + 1, (byte) ((val >>> 16) & 0xFF));
				px.put(off + 2, (byte) ((val >>> 8) & 0xFF));
				px.put(off + 3, (byte) a);
			}
		}

		int tex = glGenTextures();
		glBindTexture(GL_TEXTURE_2D, tex);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
		glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, texW, texH, 0, GL_RGBA, GL_UNSIGNED_BYTE, px);

		Entry entry = new Entry(tex, logicalW, logicalH, minX, minY);
		cache.put(img, entry);
		return entry;
	}
}
