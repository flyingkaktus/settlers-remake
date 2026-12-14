package jsettlers.main.swing.firstperson;

import java.awt.image.BufferedImage;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

import go.graphics.ImageData;
import jsettlers.graphics.image.Image;
import jsettlers.graphics.image.SingleImage;

/**
 * 2D-faithful wood pile layout and sprite-unwarped pixel-art textures for {@code TRUNK}
 * (Holzstämme) and {@code PLANK} (Bretter) in the 3D view.
 *
 * <p>Extracts the real pixel-art skin directly along the diagonal axis of the original
 * Settlers III {@code TRUNK x1} and {@code PLANK x1} sprites into a native-resolution
 * 26×20 atlas so 3D wood wears the exact original sprite texture.
 */
final class WoodPile {
	static final float LOG_BASE_YAW = -(float) (Math.PI / 4);
	static final float PLANK_BASE_YAW = (float) (Math.PI / 4);

	static final int LOG_PER_LAYER = 4;
	static final float LOG_LENGTH = 1.32f;
	static final float LOG_DIAMETER = 0.21f;
	static final float LOG_PITCH = 0.23f;

	static final int PLANK_PER_LAYER = 3;
	// A full diagonal pile spans about two tiles in the original bird view.
	static final float PLANK_LENGTH = 1.50f;
	static final float PLANK_BREADTH = 0.24f;
	static final float PLANK_THICKNESS = 0.16f;
	static final float PLANK_PITCH = 0.34f;

	static final int ATLAS_W = 26;
	static final int ATLAS_H = 20;

	private static final int[] DEFAULT_TRUNK_RAMP = {
		0x201000, 0x391800, 0x412000, 0x4a2000, 0x522900, 0x5a3100,
		0x6a3100, 0x733108, 0x7b3900, 0x834108, 0x8b4a08, 0x9c4a10,
		0xa45210, 0xb45a10, 0xc56a18, 0xd57b20, 0xde8b29
	};
	private static final int[] DEFAULT_PLANK_RAMP = {
		0x291800, 0x311800, 0x392000, 0x412900, 0x4a3100, 0x5a3100,
		0x6a4100, 0x7b4100, 0x8b4a00, 0x9c6200, 0xb45a08, 0xbd6208,
		0xc56a08, 0xcd7308, 0xd58308, 0xde8b08, 0xe69408, 0xe69c08,
		0xee9c08, 0xeea408, 0xf6ac08, 0xffb408
	};

	static final class Piece {
		final int row;
		final float yaw;
		final float alongOffset;
		final float rise;
		final float sideOffset;
		final float thickness;
		final float breadth;

		Piece(int row, float yaw, float alongOffset, float rise, float sideOffset, float thickness, float breadth) {
			this.row = row;
			this.yaw = yaw;
			this.alongOffset = alongOffset;
			this.rise = rise;
			this.sideOffset = sideOffset;
			this.thickness = thickness;
			this.breadth = breadth;
		}
	}

	private WoodPile() {}

	static int perLayer(boolean round) {
		return round ? LOG_PER_LAYER : PLANK_PER_LAYER;
	}

	static float baseYaw(boolean round) {
		return round ? LOG_BASE_YAW : PLANK_BASE_YAW;
	}

	static float breadth(boolean round) {
		return round ? LOG_DIAMETER : PLANK_BREADTH;
	}

	static float pitch(boolean round) {
		return round ? LOG_PITCH : PLANK_PITCH;
	}

	/**
	 * Computes the local-space (unit length = 1) placement for each log or plank in a stack.
	 * Layer 0 centers its pieces around the tile center; upper layers cross 90° and fill from the back edge
	 * just like the original 2D sprites ({@code x4..x8} for planks, {@code x5..x8} for trunks).
	 */
	static List<Piece> layout(boolean round, int count) {
		int clamped = Math.max(0, count);
		List<Piece> pieces = new ArrayList<>(clamped);
		int perLayer = perLayer(round);
		float breadth = breadth(round);
		float thickness = round ? LOG_DIAMETER : PLANK_THICKNESS;
		float pitch = pitch(round);
		float baseYaw = baseYaw(round);
		float crossStep = round ? (float) (Math.PI / 2) : -(float) (Math.PI / 2);
		float layerStep = round ? 0.92f : 0.98f;

		int placed = 0;
		for (int row = 0; placed < clamped; row++) {
			int n = Math.min(clamped - placed, perLayer);
			float yaw = (row & 1) == 0 ? baseYaw : baseYaw + crossStep;
			float rise = thickness * (0.5f + row * layerStep);
			int span = row == 0 ? n : perLayer;
			for (int i = 0; i < n; i++, placed++) {
				float sideOffset = (i - (span - 1) * 0.5f) * pitch;
				float alongOffset = 0.014f * ((placed * 5) % 3 - 1);
				pieces.add(new Piece(row, yaw, alongOffset, rise, sideOffset, thickness, breadth));
			}
		}
		return pieces;
	}

	/**
	 * Builds a native-resolution 26×20 pixel-art wood atlas by directly unwarping the
	 * real original 2D sprite pixels ({@code TRUNK x1} / {@code PLANK x1}).
	 */
	static BufferedImage texture(boolean round, Image originalSprite) {
		SpritePixels sprite = extractPixels(originalSprite);
		if (sprite != null) {
			return unwarpFromPixels(round, sprite);
		}
		return fallbackTexture(round);
	}

	/** Package-private for unit tests. */
	static BufferedImage unwarpFromRgba(boolean round, int width, int height, int[] rgba) {
		SpritePixels sprite = SpritePixels.fromRgba(width, height, rgba);
		return sprite != null ? unwarpFromPixels(round, sprite) : fallbackTexture(round);
	}

	private static BufferedImage unwarpFromPixels(boolean round, SpritePixels sprite) {
		return round ? unwarpTrunk(sprite) : unwarpPlank(sprite);
	}

	/**
	 * Unwarps the diagonal 30×23 {@code TRUNK x1} sprite into a 26×20 atlas:
	 * <ul>
	 *   <li>{@code y = 0..11}: real bark wrapped seamlessly around the 12-sided cylinder</li>
	 *   <li>{@code x = 0..7, y = 12..19}: real circular cut end sampled from the SE tip</li>
	 * </ul>
	 */
	private static BufferedImage unwarpTrunk(SpritePixels s) {
		BufferedImage img = new BufferedImage(ATLAS_W, ATLAS_H, BufferedImage.TYPE_INT_ARGB);
		// Normalize coordinates to the opaque bounding box (measured on 30x23 TRUNK x1).
		double sx = s.boxW / 30.0;
		double sy = s.boxH / 23.0;
		double p0x = s.minX + 3.2 * sx, p0y = s.minY + 2.2 * sy;
		double p1x = s.minX + 24.0 * sx, p1y = s.minY + 17.0 * sy;
		double dx = p1x - p0x, dy = p1y - p0y;
		double len = Math.hypot(dx, dy);
		double vx = (-dy / len) * sx, vy = (dx / len) * sy;

		// Bark strip (y = 0..11), mirrored smoothly around the circumference to stay seamless.
		for (int y = 0; y < 12; y++) {
			double u = y / 12.0;
			double tri = 1.0 - Math.abs(2.0 * u - 1.0); // 0 -> 1 -> 0
			double across = -2.1 + 4.2 * tri;
			for (int x = 0; x < ATLAS_W; x++) {
				double t = x / (double) (ATLAS_W - 1);
				int rgb = s.sampleNearestOpaque(p0x + t * dx + across * vx, p0y + t * dy + across * vy, 0x6a3100);
				img.setRGB(x, y, scaleRgb(rgb, 0.94f));
			}
		}

		// Circular cut end (x = 0..7, y = 12..19) centered on the flat SE wood face.
		double cx = s.minX + 26.8 * sx, cy = s.minY + 19.2 * sy;
		for (int y = 12; y < ATLAS_H; y++) {
			for (int x = 0; x < ATLAS_W; x++) {
				int lx = Math.min(x, 7);
				double rx = ((lx - 3.5) / 3.5) * 1.9 * sx;
				double ry = ((y - 15.5) / 3.5) * 1.9 * sy;
				int rgb = s.sampleNearestOpaque(cx + rx, cy + ry, 0x5a3100);
				img.setRGB(x, y, scaleRgb(rgb, 0.94f));
			}
		}
		return img;
	}

	/**
	 * Unwarps the diagonal 31×26 {@code PLANK x1} sprite into a 26×20 atlas:
	 * <ul>
	 *   <li>{@code y = 0..5}: real sunlit golden plank top face</li>
	 *   <li>{@code y = 6..10}: real dark shaded vertical side with double-board split</li>
	 *   <li>{@code x = 0..7, y = 11..19}: real rectangular cut end sampled from the SW end</li>
	 * </ul>
	 */
	private static BufferedImage unwarpPlank(SpritePixels s) {
		BufferedImage img = new BufferedImage(ATLAS_W, ATLAS_H, BufferedImage.TYPE_INT_ARGB);
		// Normalize coordinates to the opaque bounding box (measured on 31x26 PLANK x1).
		double sx = s.boxW / 31.0;
		double sy = s.boxH / 26.0;
		double p0x = s.minX + 6.5 * sx, p0y = s.minY + 18.2 * sy;
		double p1x = s.minX + 25.2 * sx, p1y = s.minY + 2.8 * sy;
		double dx = p1x - p0x, dy = p1y - p0y;
		double len = Math.hypot(dx, dy);
		// Perpendicular pointing down-right across the top face into the shaded vertical side.
		double vx = (-dy / len) * sx, vy = (dx / len) * sy;

		// Top face strip (y = 0..5): stays cleanly inside the golden milled top surface.
		for (int y = 0; y < 6; y++) {
			double across = -2.1 + 3.7 * (y / 5.0);
			for (int x = 0; x < ATLAS_W; x++) {
				double t = x / (double) (ATLAS_W - 1);
				int rgb = s.sampleNearestOpaque(p0x + t * dx + across * vx, p0y + t * dy + across * vy, 0xe69c08);
				// Compensate mildly for daylight()'s ~1.09x sunlit top boost.
				img.setRGB(x, y, scaleRgb(rgb, 0.93f));
			}
		}

		// Shaded vertical side strip (y = 6..10): samples the dark shaded edge & double-board seam.
		for (int y = 6; y < 11; y++) {
			double across = 2.9 + 2.3 * ((y - 6) / 4.0);
			for (int x = 0; x < ATLAS_W; x++) {
				double t = 0.06 + 0.78 * (x / (double) (ATLAS_W - 1));
				int rgb = s.sampleNearestOpaque(p0x + t * dx + across * vx, p0y + t * dy + across * vy, 0x412900);
				// Keep full original brightness on the already-shaded side (daylight reduces side normals).
				img.setRGB(x, y, scaleRgb(rgb, 1.08f));
			}
		}

		// Cut-end patch (x = 0..7, y = 11..19): sampled straight from the SW end of PLANK x1.
		for (int y = 11; y < ATLAS_H; y++) {
			double fy = (y - 11) / 8.0;
			for (int x = 0; x < ATLAS_W; x++) {
				double fx = Math.min(x, 7) / 7.0;
				double px = s.minX + (1.4 + fx * 2.8 + fy * 0.6) * sx;
				double py = s.minY + (19.0 + fx * 2.2 + fy * 2.4) * sy;
				int rgb = s.sampleNearestOpaque(px, py, 0xc56a08);
				img.setRGB(x, y, scaleRgb(rgb, 0.96f));
			}
		}
		return img;
	}

	private static SpritePixels extractPixels(Image sprite) {
		if (!(sprite instanceof SingleImage)) return null;
		ImageData data = ((SingleImage) sprite).getData();
		if (data == null || data.getWidth() <= 0 || data.getHeight() <= 0) return null;
		int w = data.getWidth(), h = data.getHeight();
		IntBuffer buf = data.getReadData32();
		int[] rgba = new int[w * h];
		for (int i = 0; i < rgba.length; i++) {
			rgba[i] = buf.get(i);
		}
		return SpritePixels.fromRgba(w, h, rgba);
	}

	private static final class SpritePixels {
		final int width, height;
		final int[] rgb; // -1 for transparent
		final int minX, minY, boxW, boxH;

		private SpritePixels(int width, int height, int[] rgb, int minX, int minY, int boxW, int boxH) {
			this.width = width;
			this.height = height;
			this.rgb = rgb;
			this.minX = minX;
			this.minY = minY;
			this.boxW = boxW;
			this.boxH = boxH;
		}

		static SpritePixels fromRgba(int width, int height, int[] rgba) {
			if (width <= 0 || height <= 0 || rgba == null || rgba.length < width * height) return null;
			int[] rgb = new int[width * height];
			int minX = width, minY = height, maxX = -1, maxY = -1;
			for (int y = 0; y < height; y++) {
				int row = y * width;
				for (int x = 0; x < width; x++) {
					int val = rgba[row + x];
					int a = val & 0xFF;
					if (a < 128) {
						rgb[row + x] = -1;
					} else {
						int r = (val >>> 24) & 0xFF;
						int g = (val >>> 16) & 0xFF;
						int b = (val >>> 8) & 0xFF;
						rgb[row + x] = (r << 16) | (g << 8) | b;
						if (x < minX) minX = x;
						if (x > maxX) maxX = x;
						if (y < minY) minY = y;
						if (y > maxY) maxY = y;
					}
				}
			}
			if (maxX < minX || maxY < minY) return null;
			int boxW = maxX - minX + 1;
			int boxH = maxY - minY + 1;
			if (boxW < 8 || boxH < 8) return null;
			return new SpritePixels(width, height, rgb, minX, minY, boxW, boxH);
		}

		int sampleNearestOpaque(double fx, double fy, int fallback) {
			int ix = (int) Math.round(fx);
			int iy = (int) Math.round(fy);
			if (ix >= 0 && ix < width && iy >= 0 && iy < height) {
				int hit = rgb[iy * width + ix];
				if (hit >= 0) return hit;
			}
			int best = -1;
			double bestDist = Double.MAX_VALUE;
			for (int radius = 1; radius <= 5; radius++) {
				for (int dy = -radius; dy <= radius; dy++) {
					int ny = iy + dy;
					if (ny < 0 || ny >= height) continue;
					int row = ny * width;
					for (int dx = -radius; dx <= radius; dx++) {
						int nx = ix + dx;
						if (nx < 0 || nx >= width) continue;
						int c = rgb[row + nx];
						if (c < 0) continue;
						double d = (nx - fx) * (nx - fx) + (ny - fy) * (ny - fy);
						if (d < bestDist) {
							bestDist = d;
							best = c;
						}
					}
				}
				if (best >= 0) return best;
			}
			return fallback;
		}
	}

	private static BufferedImage fallbackTexture(boolean round) {
		BufferedImage img = new BufferedImage(ATLAS_W, ATLAS_H, BufferedImage.TYPE_INT_ARGB);
		int[] ramp = round ? DEFAULT_TRUNK_RAMP : DEFAULT_PLANK_RAMP;
		for (int y = 0; y < ATLAS_H; y++) {
			for (int x = 0; x < ATLAS_W; x++) {
				int h = hash(x, y, round ? 17 : 29);
				double t;
				if (round) {
					t = y < 12 ? 0.30 + 0.45 * (h / 255.0) : 0.38 + 0.20 * (h / 255.0);
				} else if (y < 6) {
					t = 0.58 + 0.32 * (h / 255.0);
				} else if (y < 11) {
					t = 0.14 + 0.20 * (h / 255.0);
				} else {
					t = 0.44 + 0.28 * (h / 255.0);
				}
				img.setRGB(x, y, scaleRgb(sample(ramp, t), 0.94f));
			}
		}
		return img;
	}

	private static int sample(int[] ramp, double t) {
		int idx = (int) Math.round(Math.max(0.0, Math.min(1.0, t)) * (ramp.length - 1));
		return ramp[idx];
	}

	private static int scaleRgb(int rgb, float factor) {
		int r = Math.min(255, Math.max(0, Math.round(((rgb >> 16) & 0xFF) * factor)));
		int g = Math.min(255, Math.max(0, Math.round(((rgb >> 8) & 0xFF) * factor)));
		int b = Math.min(255, Math.max(0, Math.round((rgb & 0xFF) * factor)));
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	private static int hash(int x, int y, int seed) {
		int n = x * 374761393 + y * 668265263 + seed * 1442695041;
		n = (n ^ (n >>> 13)) * 1274126177;
		return (n ^ (n >>> 16)) & 0xFF;
	}
}
