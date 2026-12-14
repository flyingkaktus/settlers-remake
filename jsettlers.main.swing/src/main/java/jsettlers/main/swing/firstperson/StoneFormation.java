package jsettlers.main.swing.firstperson;

import java.nio.IntBuffer;
import java.util.Arrays;

import go.graphics.ImageData;
import jsettlers.graphics.image.Image;
import jsettlers.graphics.image.SingleImage;

/**
 * Builds a watertight, grounded, double-sided (front + mirrored back) 3D relief mesh
 * directly from an original 2D Settlers III quarry stone sprite ({@code Sequence 31, frames 0..12}).
 *
 * <p>Emits exact 1-pixel quads for opaque sprite pixels only, with {@code z = 0} at every
 * air-facing silhouette corner so the front ({@code +z}) and mirrored back ({@code -z})
 * shells join seamlessly with zero side gap from any 360° angle. Un-foreshortens the
 * isometric bottom overhang ({@code offsetY}) using {@link WorldGrid#PITCH} so the entire
 * rock base sits firmly planted in the terrain.
 */
final class StoneFormation {
	static final int MAX_CAPACITY = 12;
	private static final float GROUND_EMBED = 0.16f;

	private StoneFormation() {}

	/** Builds the watertight grounded front+back mirrored 3D sprite mesh for a live stone frame. */
	static SpriteMesh buildMesh(LiveSettlerTextureCache.Entry entry, Image image) {
		int w = entry.width;
		int h = entry.height;
		boolean[][] opaque = extractOpaqueMask(image, w, h);
		return buildMesh(w, h, entry.left, entry.top, opaque);
	}

	/** Package-private for unit tests. */
	static SpriteMesh buildMesh(int w, int h, int offsetX, int offsetY, boolean[][] opaque) {
		if (w <= 0 || h <= 0) {
			return SpriteMesh.quad();
		}
		float sinPitch = (float) Math.sin(WorldGrid.PITCH);

		// 1. Lowest opaque pixel row per column (for un-foreshortening the isometric ground base).
		int[] rawBottom = new int[w];
		Arrays.fill(rawBottom, -1);
		int opaqueCount = 0;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				if (opaque[y][x]) {
					opaqueCount++;
					if (y > rawBottom[x]) rawBottom[x] = y;
				}
			}
		}
		if (opaqueCount == 0) {
			return SpriteMesh.quad();
		}

		// Light 3-column smoothing across contiguous opaque columns for a clean ground rim.
		float[] bottomY = new float[w];
		float[] groundZ = new float[w];
		for (int x = 0; x < w; x++) {
			if (rawBottom[x] < 0) {
				bottomY[x] = -1f;
				groundZ[x] = 0f;
				continue;
			}
			float sum = rawBottom[x] * 2f;
			float wt = 2f;
			if (x > 0 && rawBottom[x - 1] >= 0 && Math.abs(rawBottom[x - 1] - rawBottom[x]) <= 5) {
				sum += rawBottom[x - 1];
				wt += 1f;
			}
			if (x + 1 < w && rawBottom[x + 1] >= 0 && Math.abs(rawBottom[x + 1] - rawBottom[x]) <= 5) {
				sum += rawBottom[x + 1];
				wt += 1f;
			}
			bottomY[x] = sum / wt;
			float belowAnchorPx = Math.max(0f, bottomY[x] + 1f + offsetY);
			groundZ[x] = belowAnchorPx / (WorldGrid.PIXELS * sinPitch);
		}

		// 2. 2D distance transform from air pixels (treating pixels below the rock base as solid ground).
		float[][] dist = computeSilhouetteDistance(w, h, opaque, rawBottom);

		// 3. Exact 1-pixel vertex grid (w + 1) x (h + 1):
		//    Every air-facing silhouette corner is pinned to z = 0 so front (+z) and back (-z)
		//    meet watertight along the entire rocky outline!
		float[][] vx = new float[h + 1][w + 1];
		float[][] vy = new float[h + 1][w + 1];
		float[][] vz = new float[h + 1][w + 1];

		for (int py = 0; py <= h; py++) {
			for (int px = 0; px <= w; px++) {
				float minD = minCornerDistance(dist, w, h, opaque, rawBottom, px, py);
				float z;
				if (minD <= 0f) {
					z = 0f;
				} else {
					float profileZ = (float) Math.pow(minD, 0.78) * 0.15f;
					int sxIdx = Math.min(w - 1, Math.max(0, px == w ? w - 1 : px));
					float bY = bottomY[sxIdx];
					float gZ = groundZ[sxIdx];
					if (bY >= 0 && py >= bY - 12f) {
						float fromBottom = Math.max(0f, bY + 1f - py);
						float baseBlend = Math.max(0f, 1f - fromBottom / 12f);
						// Smoothly match isometric ground depth gZ near the base while keeping edges pinched to 0.
						float edgeTaper = Math.min(1f, minD / 2.0f);
						float targetBaseZ = gZ * edgeTaper;
						z = profileZ * (1f - baseBlend) + targetBaseZ * baseBlend;
					} else {
						z = profileZ;
					}
				}
				float worldX = (offsetX + px) / WorldGrid.PIXELS;
				float screenY = -(offsetY + py) / WorldGrid.PIXELS;
				float worldY = screenY + z * sinPitch - GROUND_EMBED;

				vx[py][px] = worldX;
				vy[py][px] = worldY;
				vz[py][px] = z;
			}
		}

		// 4. Emit front (+z) and mirrored back (-z) quads for every opaque pixel.
		//    UVs sample the exact interior of pixel (x, y) so GL_NEAREST never pulls transparent neighbors.
		SpriteMesh mesh = new SpriteMesh(opaqueCount * 2);
		for (int y = 0; y < h; y++) {
			float v0 = (y + 0.15f) / h;
			float v1 = (y + 0.85f) / h;
			for (int x = 0; x < w; x++) {
				if (!opaque[y][x]) continue;
				float u0 = (x + 0.15f) / w;
				float u1 = (x + 0.85f) / w;
				// Front face (+z)
				mesh.addQuad(
						vx[y][x],         vy[y][x],         vz[y][x],         0, 0,  1, u0, v0,
						vx[y][x + 1],     vy[y][x + 1],     vz[y][x + 1],     0, 0,  1, u1, v0,
						vx[y + 1][x + 1], vy[y + 1][x + 1], vz[y + 1][x + 1], 0, 0,  1, u1, v1,
						vx[y + 1][x],     vy[y + 1][x],     vz[y + 1][x],     0, 0,  1, u0, v1);
				// Mirrored back face (-z)
				mesh.addQuad(
						vx[y][x + 1],     vy[y][x + 1],     -vz[y][x + 1],     0, 0, -1, u1, v0,
						vx[y][x],         vy[y][x],         -vz[y][x],         0, 0, -1, u0, v0,
						vx[y + 1][x],     vy[y + 1][x],     -vz[y + 1][x],     0, 0, -1, u0, v1,
						vx[y + 1][x + 1], vy[y + 1][x + 1], -vz[y + 1][x + 1], 0, 0, -1, u1, v1);
			}
		}
		return mesh;
	}

	/** Shadow footprint radius scaled to remaining stone mass. */
	static float shadowScale(int capacity) {
		int cap = Math.max(0, Math.min(MAX_CAPACITY, capacity));
		if (cap == 0) return 0.95f;
		if (cap <= 3) return 1.30f + cap * 0.10f;
		return 1.85f + (cap - 4) * 0.05f;
	}

	private static boolean isAir(int w, int h, boolean[][] opaque, int[] rawBottom, int x, int y) {
		if (x < 0 || x >= w || y < 0) return true;
		if (y >= h) return rawBottom[x] < 0; // below bottom of image is ground if column has rock
		return !opaque[y][x] && (rawBottom[x] < 0 || y < rawBottom[x]);
	}

	private static float[][] computeSilhouetteDistance(int w, int h, boolean[][] opaque, int[] rawBottom) {
		float inf = w + h + 4f;
		float[][] d = new float[h][w];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				if (isAir(w, h, opaque, rawBottom, x, y)) {
					d[y][x] = 0f;
				} else if (x == 0 || x == w - 1 || y == 0) {
					d[y][x] = 1f;
				} else {
					d[y][x] = inf;
				}
			}
		}
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				float v = d[y][x];
				if (v == 0f) continue;
				if (x > 0) v = Math.min(v, d[y][x - 1] + 1f);
				if (y > 0) v = Math.min(v, d[y - 1][x] + 1f);
				if (x > 0 && y > 0) v = Math.min(v, d[y - 1][x - 1] + 1.414f);
				if (x + 1 < w && y > 0) v = Math.min(v, d[y - 1][x + 1] + 1.414f);
				d[y][x] = v;
			}
		}
		for (int y = h - 1; y >= 0; y--) {
			for (int x = w - 1; x >= 0; x--) {
				float v = d[y][x];
				if (v == 0f) continue;
				if (x + 1 < w) v = Math.min(v, d[y][x + 1] + 1f);
				if (y + 1 < h) v = Math.min(v, d[y + 1][x] + 1f);
				if (x + 1 < w && y + 1 < h) v = Math.min(v, d[y + 1][x + 1] + 1.414f);
				if (x > 0 && y + 1 < h) v = Math.min(v, d[y + 1][x - 1] + 1.414f);
				d[y][x] = v;
			}
		}
		return d;
	}

	/**
	 * Returns 0 if any of the 4 pixels touching grid corner {@code (px, py)} is air,
	 * guaranteeing that every silhouette boundary vertex lies strictly on {@code z = 0}.
	 */
	private static float minCornerDistance(float[][] dist, int w, int h, boolean[][] opaque,
			int[] rawBottom, int px, int py) {
		float sum = 0f;
		int count = 0;
		for (int dy = -1; dy <= 0; dy++) {
			int y = py + dy;
			for (int dx = -1; dx <= 0; dx++) {
				int x = px + dx;
				if (isAir(w, h, opaque, rawBottom, x, y)) {
					return 0f;
				}
				if (x >= 0 && x < w && y >= 0 && y < h) {
					sum += dist[y][x];
					count++;
				}
			}
		}
		return count > 0 ? sum / count : 0f;
	}

	private static boolean[][] extractOpaqueMask(Image image, int logicalW, int logicalH) {
		boolean[][] mask = new boolean[logicalH][logicalW];
		if (!(image instanceof SingleImage)) {
			for (boolean[] row : mask) Arrays.fill(row, true);
			return mask;
		}
		ImageData data = ((SingleImage) image).getData();
		if (data == null || data.getWidth() <= 0 || data.getHeight() <= 0) {
			for (boolean[] row : mask) Arrays.fill(row, true);
			return mask;
		}
		int dw = data.getWidth(), dh = data.getHeight();
		IntBuffer buf = data.getReadData32();
		for (int y = 0; y < logicalH; y++) {
			int sy = Math.min(dh - 1, (int) ((y + 0.5f) * dh / logicalH));
			int row = sy * dw;
			for (int x = 0; x < logicalW; x++) {
				int sx = Math.min(dw - 1, (int) ((x + 0.5f) * dw / logicalW));
				mask[y][x] = (buf.get(row + sx) & 0xFF) >= 128;
			}
		}
		return mask;
	}
}
