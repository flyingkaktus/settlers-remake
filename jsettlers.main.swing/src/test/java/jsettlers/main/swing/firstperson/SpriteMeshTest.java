package jsettlers.main.swing.firstperson;

import java.awt.image.BufferedImage;
import java.util.List;
import org.junit.Test;
import jsettlers.common.movable.EDirection;
import static org.junit.Assert.*;

public class SpriteMeshTest {
	@Test
	public void diagonalHoovesMeetAtGroundHeight() {
		LiveSettlerTextureCache.Entry entry = new LiveSettlerTextureCache.Entry(0, 32, 40, -16, -32);
		for (EDirection frame : EDirection.VALUES) {
			SpriteMesh mesh = SpriteMesh.donkey(entry, frame);
			float slope = frame == EDirection.SOUTH_EAST || frame == EDirection.NORTH_WEST ? 1 :
					frame.isHorizontal ? 0 : -1;
			for (int column : new int[]{4, 12}) {
				int i = column * 12;
				float lift = Math.signum(mesh.positions[i]) * slope * 5;
				assertEquals(0, mesh.positions[i+1] + 8 - lift, .001f);
				assertEquals(lift, mesh.positions[i+2] * Math.sin(WorldGrid.PITCH), .001);
			}
		}
	}

	@Test
	public void woodHasFullDepthAndTextureCoordinatesInsideSprite() {
		for (SpriteMesh mesh : new SpriteMesh[]{SpriteMesh.log(), SpriteMesh.plank()}) {
			for (int index : mesh.indices) assertTrue(index >= 0 && index < mesh.positions.length / 3);
			for (float uv : mesh.uv) assertTrue(uv >= 0 && uv <= 1);
			for (int axis = 0; axis < 3; axis++) {
				float min = 1, max = -1;
				for (int i = axis; i < mesh.positions.length; i += 3) {
					min = Math.min(min, mesh.positions[i]);
					max = Math.max(max, mesh.positions[i]);
				}
				assertEquals(-.5f, min, .001f);
				assertEquals(.5f, max, .001f);
			}
		}
	}

	@Test
	public void woodPileUsesOriginal2DCrissCrossStackingAndSpacing() {
		// TRUNK x8: 4 NW->SE logs on layer 0, 4 SW->NE logs crossed 90 deg on layer 1.
		List<WoodPile.Piece> trunks = WoodPile.layout(true, 8);
		assertEquals(8, trunks.size());
		for (int i = 0; i < 4; i++) {
			assertEquals(0, trunks.get(i).row);
			assertEquals(WoodPile.LOG_BASE_YAW, trunks.get(i).yaw, .001f);
		}
		for (int i = 4; i < 8; i++) {
			assertEquals(1, trunks.get(i).row);
			assertEquals(Math.PI / 2, Math.abs(trunks.get(i).yaw - WoodPile.LOG_BASE_YAW), .001f);
		}
		assertTrue("Logs should leave a narrow seam between neighbours",
				WoodPile.LOG_PITCH > WoodPile.LOG_DIAMETER);

		// PLANK x8: 3 SW->NE on layer 0, 3 NW->SE on layer 1, 2 SW->NE on layer 2, with clear lattice gaps.
		List<WoodPile.Piece> planks = WoodPile.layout(false, 8);
		assertEquals(8, planks.size());
		assertEquals(0, planks.get(0).row);
		assertEquals(0, planks.get(2).row);
		assertEquals(1, planks.get(3).row);
		assertEquals(1, planks.get(5).row);
		assertEquals(2, planks.get(6).row);
		assertEquals(2, planks.get(7).row);
		assertEquals(WoodPile.PLANK_BASE_YAW, planks.get(0).yaw, .001f);
		assertEquals(Math.PI / 2, Math.abs(planks.get(3).yaw - planks.get(0).yaw), .001f);
		assertEquals(planks.get(0).yaw, planks.get(6).yaw, .001f);
		assertTrue("Planks should be wider than thick", WoodPile.PLANK_BREADTH > WoodPile.PLANK_THICKNESS * 1.3f);
		assertTrue("Planks should leave clear 2D-style gaps", WoodPile.PLANK_PITCH > WoodPile.PLANK_BREADTH * 1.4f);
	}

	@Test
	public void woodTexturesMatch2DContrastAndPalette() {
		BufferedImage trunk = WoodPile.texture(true, null);
		BufferedImage plank = WoodPile.texture(false, null);
		assertEquals(WoodPile.ATLAS_W, trunk.getWidth());
		assertEquals(WoodPile.ATLAS_H, trunk.getHeight());
		assertEquals(WoodPile.ATLAS_W, plank.getWidth());
		assertEquals(WoodPile.ATLAS_H, plank.getHeight());

		double trunkBarkLum = avgLuminance(trunk, 0, 0, WoodPile.ATLAS_W, 12);
		double plankTopLum = avgLuminance(plank, 0, 0, WoodPile.ATLAS_W, 6);
		double plankSideLum = avgLuminance(plank, 0, 6, WoodPile.ATLAS_W, 5);

		assertTrue("Plank top should be brighter golden wood than dark trunk bark",
				plankTopLum > trunkBarkLum + 25.0);
		assertTrue("Plank shaded side should be significantly darker than its golden top",
				plankTopLum > plankSideLum * 1.8);
	}

	@Test
	public void directSpriteUnwarpPreservesOriginalTopAndSidePixels() {
		// Synthetic 31x26 diagonal plank sprite with bright golden top and dark shaded side.
		int w = 31, h = 26;
		int[] rgba = new int[w * h];
		double p0x = 6.5, p0y = 18.2, dx = 18.7, dy = -15.4, len = Math.hypot(dx, dy);
		double ux = dx / len, uy = dy / len, vx = -uy, vy = ux;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				double along = (x - p0x) * ux + (y - p0y) * uy;
				double across = (x - p0x) * vx + (y - p0y) * vy;
				if (along >= -4 && along <= len + 2 && across >= -2.5 && across <= 5.5) {
					rgba[y * w + x] = across < 2.2
							? (240 << 24) | (170 << 16) | (10 << 8) | 0xFF
							: (60 << 24) | (32 << 16) | (4 << 8) | 0xFF;
				}
			}
		}
		BufferedImage unwarped = WoodPile.unwarpFromRgba(false, w, h, rgba);
		double topLum = avgLuminance(unwarped, 0, 0, WoodPile.ATLAS_W, 6);
		double sideLum = avgLuminance(unwarped, 0, 6, WoodPile.ATLAS_W, 5);
		assertTrue("Unwarped top strip should carry bright golden pixels: " + topLum, topLum > 150.0);
		assertTrue("Unwarped side strip should carry dark shaded pixels: " + sideLum, sideLum < 60.0);
	}

	@Test
	public void stoneReliefMirrorsFrontToBackAndGroundsOverhang() {
		// Synthetic 42x61 diamond-based stone sprite with offset (-20, -50), matching Sequence 31 frame 0.
		int w = 42, h = 61;
		boolean[][] opaque = new boolean[h][w];
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				int dx = Math.abs(x - 20);
				// Tapered peak at top, diamond overhang below row 50 down to row 60 at center.
				boolean inTop = y <= 50 && dx <= (int) (3 + 17 * (y / 50.0));
				boolean inOverhang = y > 50 && dx <= (int) (20 * ((60 - y) / 10.0));
				opaque[y][x] = inTop || inOverhang;
			}
		}
		SpriteMesh mesh = StoneFormation.buildMesh(w, h, -20, -50, opaque);
		assertTrue(mesh.indices.length > 0);
		for (int idx : mesh.indices) assertTrue(idx >= 0 && idx < mesh.positions.length / 3);
		for (float uv : mesh.uv) assertTrue(uv >= 0 && uv <= 1);

		float minZ = Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
		float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
		for (int i = 0; i < mesh.positions.length; i += 3) {
			float y = mesh.positions[i + 1];
			float z = mesh.positions[i + 2];
			minY = Math.min(minY, y);
			maxY = Math.max(maxY, y);
			minZ = Math.min(minZ, z);
			maxZ = Math.max(maxZ, z);
		}
		// Symmetric front (+z) and mirrored back (-z) with substantial 3D thickness.
		assertEquals(-minZ, maxZ, 0.001f);
		assertTrue("Stone relief should have realistic 3D front-to-back depth: " + maxZ, maxZ > 0.7f);
		// Silhouette vertices must reach z = 0 so front and back shells close watertight with no side gap.
		boolean hasZeroSeam = false;
		for (int i = 2; i < mesh.positions.length; i += 3) {
			if (Math.abs(mesh.positions[i]) < 0.0001f) { hasZeroSeam = true; break; }
		}
		assertTrue("Silhouette boundary must meet watertight at z = 0", hasZeroSeam);
		// Base is un-foreshortened cleanly onto ground (around -0.16), never floating high above 0.
		assertTrue("Bottom should sit flush/embedded in ground: " + minY, minY <= -0.10f && minY > -0.45f);
		assertTrue("Top spire should retain full 2D height: " + maxY, maxY > 2.8f);
	}

	private static double avgLuminance(BufferedImage img, int x0, int y0, int w, int h) {
		double sum = 0;
		for (int y = y0; y < y0 + h; y++) {
			for (int x = x0; x < x0 + w; x++) {
				int argb = img.getRGB(x, y);
				assertEquals(0xFF, (argb >>> 24) & 0xFF);
				int r = (argb >> 16) & 0xFF, g = (argb >> 8) & 0xFF, b = argb & 0xFF;
				sum += 0.299 * r + 0.587 * g + 0.114 * b;
			}
		}
		return sum / (w * h);
	}
}
