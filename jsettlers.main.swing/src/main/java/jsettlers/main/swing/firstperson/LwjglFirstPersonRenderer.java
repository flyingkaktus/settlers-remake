package jsettlers.main.swing.firstperson;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import go.graphics.GLDrawContext;
import go.graphics.swing.opengl.LWJGLDrawContext;
import jsettlers.common.buildings.EBuildingType;
import jsettlers.common.buildings.IBuilding;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.mapobject.EMapObjectType;
import jsettlers.common.mapobject.IMapObject;
import jsettlers.graphics.map.firstperson.FirstPersonRendererProvider;
import jsettlers.graphics.map.firstperson.GraphicsMode;
import jsettlers.graphics.map.firstperson.IFirstPersonRenderer;

/**
 * Experimental first-person view for the desktop (LWJGL/OpenGL) prototype.
 * Renders a heightfield excerpt of the <em>actual running game map</em> around the
 * lumberjack building (falling back to the first building) plus the sprite-generated
 * GLB placed at that building's position. 1 map tile = 1 world unit horizontally.
 * Toggle with F9 in the running game; WASD/arrows move, mouse motion looks around.
 */
public final class LwjglFirstPersonRenderer implements IFirstPersonRenderer {

	// 1 world unit = 1 tile horizontally; game draw-Y per height unit is 2 per 16 draw-X units (DrawConstants) -> 0.125
	private static final float HEIGHT_SCALE = 0.125f;
	/** Original sprite pixels per tile (isometric diamond width 2*DISTANCE_X at zoom 1): unified px→world conversion for all billboards. */
	private static final float PX_PER_TILE = 32f;
	private static final float EYE_HEIGHT = 3.2f;
	private static final int TERRAIN_RADIUS = 36;
	private static final float STEP = 0.45f;

	private Path glbPath;
	private boolean initialized = false;
	private boolean initFailed = false;

	// GL objects
	private int program = -1;
	private int uMvp = -1, uModel = -1, uUseTex = -1, uAlphaTest = -1, uUnlit = -1;
	private int quadVao = -1;
	private final Map<String, Integer> spriteTexCache = new HashMap<>();
	private final Map<String, int[]> spriteDimCache = new HashMap<>();
	private Map<String, int[]> origFigureSizes;
	private Map<String, int[]> origBuildingSizes;
	private Map<String, int[]> origItemSizes;
	private Map<String, int[]> origPileSizes;

	/** Original pixel sizes from graphics-upscaled/*_sizes.tsv so upscaled sprites keep original proportions. */
	private Map<String, int[]> origSizes(String file) {
		Map<String, int[]> map = new HashMap<>();
		try {
			Path parent = modelsDir().getParent();
			Path p = parent != null ? parent.resolve("graphics-upscaled").resolve(file) : null;
			if (p != null && java.nio.file.Files.exists(p)) {
				for (String line : java.nio.file.Files.readAllLines(p)) {
					String[] parts = line.split("\t");
					if (parts.length == 3 && !"name".equals(parts[0])) {
						map.put(parts[0], new int[]{Integer.parseInt(parts[1]), Integer.parseInt(parts[2])});
					}
				}
			}
		} catch (Exception ignored) {
		}
		return map;
	}

	private int[] origFigureSize(String base) {
		if (origFigureSizes == null) origFigureSizes = origSizes("figure_sizes.tsv");
		return origFigureSizes.get(base.replaceAll("_walk[01]$", ""));
	}
	private int terrainVao = -1, terrainVbo = -1, terrainIbo = -1, terrainIndexCount = 0;
	private Map<Integer, Integer> atlasIndexCache = null;
	private int mapWidth = 0, mapHeight = 0;
	private int modelVao = -1, modelVboPos = -1, modelVboNorm = -1, modelVboUv = -1, modelIbo = -1;
	private int modelIndexCount = 0, modelTexture = -1;
	private GlbLoader.Model model;

	// Per-building-type GLB cache for drawing ALL buildings in the FP terrain patch,
	// not just the nearest one. Keyed by enum name + civilisation.
	private final Map<String, LoadedTypeModel> typeCache = new HashMap<>();
	private Map<String, float[]> footprints; // type -> [dxMin, dxMax, dyMin, dyMax]

	private Map<String, float[]> footprints() {
		if (footprints != null) return footprints;
		footprints = new HashMap<>();
		try {
			Path models = Path.of(System.getProperty("jsettlers.bird3d.models", "sprite3d-pipeline/output/roman/graphics-glb"));
			for (String line : java.nio.file.Files.readAllLines(models.resolve("footprints.tsv"))) {
				String[] p = line.split("\t");
				if (p.length == 5) footprints.put(p[0], new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[4])});
			}
		} catch (Exception ignored) {
		}
		return footprints;
	}

	private static final class LoadedTypeModel {
		int vao, indexCount, texture = -1;
	}

	private LoadedTypeModel loadTypeModel(jsettlers.common.player.ECivilisation civ, EBuildingType type) {
		if (civ != jsettlers.common.player.ECivilisation.ROMAN) return null;
		return loadModelFile("roman_building_" + type.name().toLowerCase(Locale.ROOT));
	}

	private LoadedTypeModel loadModelFile(String baseName) {
		String key = "FILE_" + baseName;
		if (typeCache.containsKey(key)) return typeCache.get(key);
		LoadedTypeModel result = null;
		try {
			{
				Path p = Path.of(System.getProperty("jsettlers.bird3d.models", "sprite3d-pipeline/output/roman/graphics-glb"))
						.resolve(baseName + ".glb");
				if (java.nio.file.Files.exists(p)) {
					GlbLoader.Model m = GlbLoader.load(p);
					result = new LoadedTypeModel();
					result.vao = glGenVertexArrays();
					glBindVertexArray(result.vao);
					upload(m.positions, 0, 3);
					upload(m.normals != null ? m.normals : new float[m.positions.length], 1, 3);
					upload(m.uvs != null ? m.uvs : new float[m.positions.length / 3 * 2], 2, 2);
					int colVbo = glGenBuffers(); glBindBuffer(GL_ARRAY_BUFFER, colVbo);
					float[] white = new float[m.positions.length / 3 * 4];
					java.util.Arrays.fill(white, 1f);
					FloatBuffer fb = BufferUtils.createFloatBuffer(white.length); fb.put(white); fb.flip();
					glBufferData(GL_ARRAY_BUFFER, fb, GL_STATIC_DRAW);
					glEnableVertexAttribArray(3); glVertexAttribPointer(3, 4, GL_FLOAT, false, 16, 0);
					int ibo = glGenBuffers(); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
					IntBuffer ib = BufferUtils.createIntBuffer(m.indices.length); ib.put(m.indices); ib.flip();
					glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
					result.indexCount = m.indices.length;
					glBindVertexArray(0);
					if (m.imageBytes != null) {
						BufferedImage img = ImageIO.read(new ByteArrayInputStream(m.imageBytes));
						if (img != null) {
							int tex = glGenTextures();
							glBindTexture(GL_TEXTURE_2D, tex);
							glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
							glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
							glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
							glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
							int w = img.getWidth(), h = img.getHeight();
							ByteBuffer px = BufferUtils.createByteBuffer(w * h * 4);
							for (int y = 0; y < h; y++)
								for (int x = 0; x < w; x++) {
									int argb = img.getRGB(x, y);
									px.put((byte) ((argb >> 16) & 0xFF)); px.put((byte) ((argb >> 8) & 0xFF));
									px.put((byte) (argb & 0xFF)); px.put((byte) ((argb >> 24) & 0xFF));
								}
							px.flip();
							glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, px);
							result.texture = tex;
						}
					}
				}
			}
		} catch (Throwable t) {
			System.err.println("[FP] type model load failed for " + key + ": " + t);
			result = null;
		}
		typeCache.put(key, result);
		return result;
	}

	// placement / camera in tile coordinates
	private int buildingX, buildingY;
	private int centerX, centerY; // tile at screen centre when FP was toggled on
	private EBuildingType buildingType;
	private jsettlers.common.player.ECivilisation buildingCiv;
	private float camX, camY; // tile coords
	private String heldKey = null; // currently held movement key (lowercase), null = none
	private long lastFrameNanos = 0;
	private float yaw = -2.35f, pitch = -0.08f; // radians; yaw 0 = +x
	private float lastMouseX = -1, lastMouseY = -1;
	private int frames = 0;
	private boolean screenshotDone = false;

	public LwjglFirstPersonRenderer(Path glbPath) {
		this.glbPath = glbPath;
	}

	@Override
	public void draw(GLDrawContext gl, IGraphicsGrid map, jsettlers.graphics.map.MapDrawContext context, int width, int height) {
		if (!(gl instanceof LWJGLDrawContext)) {
			return; // prototype targets the LWJGL/OpenGL desktop backend only
		}
		try {
			if (!initialized && !initFailed) {
				init(map, context, width, height);
				initialized = true;
			}
			if (initFailed) return;
			renderFrame(map, width, height);
		} catch (Throwable t) {
			initFailed = true;
			System.err.println("[FP] first-person renderer failed, staying in normal view unless toggled:");
			t.printStackTrace();
		} finally {
			// Our raw GL calls desync LWJGLDrawContext's binding caches.
			((LWJGLDrawContext) gl).resetBindingCaches();
		}
	}

	private void init(IGraphicsGrid map, jsettlers.graphics.map.MapDrawContext context, int width, int height) throws Exception {
		// Start where the player currently looks (screen centre), not at an arbitrary building.
		centerX = map.getWidth() / 2;
		centerY = map.getHeight() / 2;
		if (context != null) {
			try {
				jsettlers.common.position.ShortPoint2D c = context.getPositionOnScreen(width / 2f, height / 2f);
				if (c != null) {
					centerX = Math.max(0, Math.min(map.getWidth() - 1, c.x));
					centerY = Math.max(0, Math.min(map.getHeight() - 1, c.y));
				}
			} catch (Throwable ignored) {
			}
		}
		findBuilding(map);
		buildTerrain(map);
		compileProgram();
		Path chosenGlb = glbPath;
		if (buildingType != null && buildingCiv == jsettlers.common.player.ECivilisation.ROMAN) {
			Path roman = Path.of(System.getProperty("jsettlers.bird3d.models", "sprite3d-pipeline/output/roman/graphics-glb"))
					.resolve("roman_building_" + buildingType.name().toLowerCase(java.util.Locale.ROOT) + ".glb");
			if (java.nio.file.Files.exists(roman)) chosenGlb = roman;
		}
		if (FirstPersonRendererProvider.getGraphicsMode().usesGlbBuildings() && chosenGlb != null && java.nio.file.Files.exists(chosenGlb)) {
			model = GlbLoader.load(chosenGlb);
			glbPath = chosenGlb;
			uploadModel();
			System.out.println("[FP] loaded GLB " + glbPath + " verts=" + (model.positions.length / 3)
					+ " tris=" + model.indices.length / 3 + " bbox=" + java.util.Arrays.toString(model.bboxMax));
		} else {
			System.out.println("[FP] GLB not found (" + glbPath + "), terrain only");
		}
		// Camera stands at the screen centre (where the player was looking in bird view)
		// and looks roughly toward the nearest building if one is within 30 tiles,
		// otherwise north (up-screen in bird view). No auto-centring on the building.
		float distToBuilding = (float) Math.hypot(buildingX - centerX, buildingY - centerY);
		camX = centerX + 0.5f;
		camY = centerY + 0.5f;
		// Mayor avatar: spawn at the camera start; a targeted mayor becomes the camera position (his POV).
		if (!FirstPersonRendererProvider.hasMayor()) {
			FirstPersonRendererProvider.setMayorPosition(camX, camY);
		} else if (FirstPersonRendererProvider.isMayorTargeted()) {
			camX = FirstPersonRendererProvider.getMayorX();
			camY = FirstPersonRendererProvider.getMayorY();
		}
		if (buildingType != null && distToBuilding <= 30f && distToBuilding > 1f) {
			yaw = (float) Math.atan2(buildingY - camY, buildingX - camX);
		} else {
			yaw = (float) -Math.PI / 2f; // look north (-tileY)
		}
		pitch = -0.08f;
		String yawOverride = System.getProperty("jsettlers.fp.yawDeg");
		if (yawOverride != null) {
			yaw = (float) Math.toRadians(Double.parseDouble(yawOverride));
		}
		String dbg = "[FP] center tile=" + centerX + "," + centerY + " building=" + buildingType + "/" + buildingCiv
				+ " tile=" + buildingX + "," + buildingY + " cam=" + camX + "," + camY
				+ " pitch=" + pitch + " yaw=" + yaw + " model=" + (model != null)
				+ (model != null ? (" verts=" + model.positions.length / 3 + " tris=" + model.indices.length / 3
						+ " bboxMax=" + java.util.Arrays.toString(model.bboxMax) + " tex=" + (model.imageBytes != null)) : "")
				+ " glbExists=" + (glbPath != null && java.nio.file.Files.exists(glbPath)) + " glb=" + glbPath;
		System.err.println(dbg);
		try {
			String dbgPath = System.getProperty("jsettlers.fp.debug", "/tmp/jsettlers-fp-debug.txt");
			java.nio.file.Files.writeString(java.nio.file.Path.of(dbgPath), dbg + "\n");
		} catch (Exception ignored) {
		}
		glEnable(GL_DEPTH_TEST);
		glEnable(GL_BLEND);
		glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
	}

	private int terrainCx, terrainCy;

	/** Nearest building to the screen-centre tile (lumberjacks preferred). */
	private void findBuilding(IGraphicsGrid map) {
		int w = map.getWidth(), h = map.getHeight();
		double bestScore = Double.MAX_VALUE;
		int bestX = -1, bestY = -1;
		EBuildingType bestType = null;
		jsettlers.common.player.ECivilisation bestCiv = null;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				IMapObject o = map.getVisibleMapObjectsAt(x, y);
				while (o != null) {
					if (o.getObjectType() == EMapObjectType.BUILDING && o instanceof IBuilding) {
						IBuilding b = (IBuilding) o;
						try {
							if (b.getBuildingVariant() != null) {
								double dist = Math.hypot(x - centerX, y - centerY);
								double score = dist - (b.getBuildingVariant().getType() == EBuildingType.LUMBERJACK ? 5.0 : 0.0);
								if (score < bestScore) {
									bestScore = score; bestX = x; bestY = y;
									bestType = b.getBuildingVariant().getType();
									bestCiv = b.getBuildingVariant().getCivilisation();
								}
							}
						} catch (Throwable ignored) {
						}
					}
					o = o.getNextObject();
				}
			}
		}
		if (bestX >= 0) {
			buildingX = bestX; buildingY = bestY; buildingType = bestType; buildingCiv = bestCiv;
		} else {
			buildingX = centerX; buildingY = centerY;
		}
		// Terrain patch always centred where the player was looking.
		terrainCx = centerX;
		terrainCy = centerY;
	}

	private float terrainHeight(IGraphicsGrid map, int x, int y) {
		x = Math.max(0, Math.min(map.getWidth() - 1, x));
		y = Math.max(0, Math.min(map.getHeight() - 1, y));
		return map.getVisibleHeightAt(x, y) * HEIGHT_SCALE;
	}

	private int terrainTexture = -1;

	private Map<Integer, Integer> loadAtlasIndex(Path modelsDir) {
		Map<Integer, Integer> map2 = new HashMap<>();
		try {
			for (String line : java.nio.file.Files.readAllLines(modelsDir.resolve("atlas_index.tsv"))) {
				if (line.startsWith("#") || line.isBlank()) continue;
				String[] p = line.split("\t");
				map2.put(Integer.parseInt(p[0]), Integer.parseInt(p[1]));
			}
		} catch (Exception ignored) {
		}
		return map2;
	}

	private int uploadAtlasTexture(Path modelsDir) {
		try {
			java.io.File f = modelsDir.resolve("landscape_atlas.png").toFile();
			if (!f.exists()) return -1;
			BufferedImage img = ImageIO.read(f);
			if (img == null) return -1;
			int tex = glGenTextures();
			glBindTexture(GL_TEXTURE_2D, tex);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
			int w = img.getWidth(), h = img.getHeight();
			ByteBuffer px = BufferUtils.createByteBuffer(w * h * 4);
			for (int y = 0; y < h; y++)
				for (int x = 0; x < w; x++) {
					int argb = img.getRGB(x, y);
					px.put((byte) ((argb >> 16) & 0xFF)); px.put((byte) ((argb >> 8) & 0xFF));
					px.put((byte) (argb & 0xFF)); px.put((byte) ((argb >> 24) & 0xFF));
				}
			px.flip();
			glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, px);
			glGenerateMipmap(GL_TEXTURE_2D);
			return tex;
		} catch (Exception e) {
			System.err.println("[FP] terrain atlas load failed: " + e);
			return -1;
		}
	}

	private void buildTerrain(IGraphicsGrid map) {
		Path modelsDir = Path.of(System.getProperty("jsettlers.bird3d.models", "sprite3d-pipeline/output/roman/graphics-glb"));
		mapWidth = map.getWidth();
		mapHeight = map.getHeight();
		// Atlas texture is loaded once; rebuilds (patch recentring while walking) only rebuild geometry.
		if (atlasIndexCache == null) {
			atlasIndexCache = loadAtlasIndex(modelsDir);
			terrainTexture = atlasIndexCache.isEmpty() ? -1 : uploadAtlasTexture(modelsDir);
		}
		if (terrainVao != -1) {
			glDeleteVertexArrays(terrainVao);
			glDeleteBuffers(terrainVbo);
			if (terrainIbo != -1) glDeleteBuffers(terrainIbo);
			terrainVao = -1;
		}
		if (terrainTexture != -1) {
			buildTerrainTextured(map, atlasIndexCache);
			return;
		}
		buildTerrainColored(map);
	}

	private void buildTerrainTextured(IGraphicsGrid map, Map<Integer, Integer> atlasIndex) {
		int r = TERRAIN_RADIUS;
		int tiles = 2 * r;
		// per-tile quad: pos3 + norm3 + uv2 + color4 = 12 floats
		float[] verts = new float[tiles * tiles * 4 * 12];
		int[] idx = new int[tiles * tiles * 6];
		int p = 0, ii = 0;
		final int atlasCols = 8, cellPx = 128, atlasW = 1024, atlasH = 512;
		for (int ty = terrainCy - r; ty < terrainCy + r; ty++) {
			for (int tx = terrainCx - r; tx < terrainCx + r; tx++) {
				int cx = Math.max(0, Math.min(map.getWidth() - 1, tx));
				int cy = Math.max(0, Math.min(map.getHeight() - 1, ty));
				int typeNum = 0;
				try {
					typeNum = map.getVisibleLandscapeTypeAt(cx, cy).getImageNumber();
				} catch (Throwable ignored) {
				}
				int cell = atlasIndex.getOrDefault(typeNum, 0);
				float cellU = (cell % atlasCols) * cellPx, cellV = (cell / atlasCols) * cellPx;
				float inset = 1.5f;
				float u0 = (cellU + inset) / atlasW, u1 = (cellU + cellPx - inset) / atlasW;
				// GL texture row 0 (first uploaded) = image top row, so v grows with image rows
				float vTop = (cellV + inset) / atlasH, vBot = (cellV + cellPx - inset) / atlasH;
				int[][] corners = {{tx, ty}, {tx + 1, ty}, {tx, ty + 1}, {tx + 1, ty + 1}};
				float[][] uvs = {{u0, vTop}, {u1, vTop}, {u0, vBot}, {u1, vBot}};
				int base = p / 12;
				for (int c = 0; c < 4; c++) {
					int gx = corners[c][0], gy = corners[c][1];
					float h = terrainHeight(map, gx, gy);
					float hx1 = terrainHeight(map, gx - 1, gy), hx2 = terrainHeight(map, gx + 1, gy);
					float hy1 = terrainHeight(map, gx, gy - 1), hy2 = terrainHeight(map, gx, gy + 1);
					float nx = hx1 - hx2, ny = 2f, nz = hy1 - hy2;
					float len = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
					verts[p++] = gx; verts[p++] = h; verts[p++] = gy;
					verts[p++] = nx / len; verts[p++] = ny / len; verts[p++] = nz / len;
					verts[p++] = uvs[c][0]; verts[p++] = uvs[c][1];
					verts[p++] = 1f; verts[p++] = 1f; verts[p++] = 1f; verts[p++] = 1f;
				}
				idx[ii++] = base; idx[ii++] = base + 2; idx[ii++] = base + 1;
				idx[ii++] = base + 1; idx[ii++] = base + 2; idx[ii++] = base + 3;
			}
		}
		terrainIndexCount = idx.length;
		terrainVao = glGenVertexArrays();
		glBindVertexArray(terrainVao);
		terrainVbo = glGenBuffers();
		glBindBuffer(GL_ARRAY_BUFFER, terrainVbo);
		FloatBuffer fb = BufferUtils.createFloatBuffer(verts.length); fb.put(verts); fb.flip();
		glBufferData(GL_ARRAY_BUFFER, fb, GL_STATIC_DRAW);
		glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 12 * 4, 0);
		glEnableVertexAttribArray(1); glVertexAttribPointer(1, 3, GL_FLOAT, false, 12 * 4, 3 * 4);
		glEnableVertexAttribArray(2); glVertexAttribPointer(2, 2, GL_FLOAT, false, 12 * 4, 6 * 4);
		glEnableVertexAttribArray(3); glVertexAttribPointer(3, 4, GL_FLOAT, false, 12 * 4, 8 * 4);
		int ibo = terrainIbo = glGenBuffers();
		glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
		IntBuffer ib = BufferUtils.createIntBuffer(idx.length); ib.put(idx); ib.flip();
		glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
		glBindVertexArray(0);
	}

	private void buildTerrainColored(IGraphicsGrid map) {
		int r = TERRAIN_RADIUS;
		int n = 2 * r + 1;
		float[] verts = new float[n * n * (3 + 4)]; // pos3 + color4
		int p = 0;
		for (int ty = terrainCy - r; ty <= terrainCy + r; ty++) {
			for (int tx = terrainCx - r; tx <= terrainCx + r; tx++) {
				int cx = Math.max(0, Math.min(map.getWidth() - 1, tx));
				int cy = Math.max(0, Math.min(map.getHeight() - 1, ty));
				float z = terrainHeight(map, tx, ty);
				jsettlers.common.Color c = null;
				try {
					c = map.getVisibleLandscapeTypeAt(cx, cy).getColor();
				} catch (Throwable ignored) {
				}
				float cr = 0.25f, cg = 0.5f, cb = 0.2f;
				if (c != null) { cr = c.getRed(); cg = c.getGreen(); cb = c.getBlue(); }
				// slope -> rock, deterministic per-tile variation (real map heights via neighbours)
				float hC = map.getVisibleHeightAt(cx, cy);
				float slope = Math.max(Math.abs(hC - map.getVisibleHeightAt(Math.min(map.getWidth() - 1, cx + 1), cy)),
						Math.abs(hC - map.getVisibleHeightAt(cx, Math.min(map.getHeight() - 1, cy + 1))));
				if (slope >= 3) {
					float rock = Math.min(1f, (slope - 2) / 6f);
					cr = cr * (1 - rock) + 0.45f * rock;
					cg = cg * (1 - rock) + 0.44f * rock;
					cb = cb * (1 - rock) + 0.42f * rock;
				}
				int hash = ((tx * 73856093) ^ (ty * 19349663)) & 7;
				float vary = 0.94f + hash * 0.015f;
				cr *= vary; cg *= vary; cb *= vary;
				verts[p++] = tx; verts[p++] = z; verts[p++] = ty;
				verts[p++] = cr; verts[p++] = cg; verts[p++] = cb; verts[p++] = 1f;
			}
		}
		int[] idx = new int[(n - 1) * (n - 1) * 6];
		int ii = 0;
		for (int j = 0; j < n - 1; j++) {
			for (int i = 0; i < n - 1; i++) {
				int a = j * n + i, b = a + 1, c2 = a + n, d = c2 + 1;
				idx[ii++] = a; idx[ii++] = c2; idx[ii++] = b;
				idx[ii++] = b; idx[ii++] = c2; idx[ii++] = d;
			}
		}
		terrainIndexCount = idx.length;
		terrainVao = glGenVertexArrays();
		glBindVertexArray(terrainVao);
		terrainVbo = glGenBuffers();
		glBindBuffer(GL_ARRAY_BUFFER, terrainVbo);
		FloatBuffer fb = BufferUtils.createFloatBuffer(verts.length); fb.put(verts); fb.flip();
		glBufferData(GL_ARRAY_BUFFER, fb, GL_STATIC_DRAW);
		glEnableVertexAttribArray(0); glVertexAttribPointer(0, 3, GL_FLOAT, false, 7 * 4, 0);
		glEnableVertexAttribArray(3); glVertexAttribPointer(3, 4, GL_FLOAT, false, 7 * 4, 3 * 4);
		int ibo = terrainIbo = glGenBuffers();
		glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
		IntBuffer ib = BufferUtils.createIntBuffer(idx.length); ib.put(idx); ib.flip();
		glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
		glBindVertexArray(0);
	}

	private void compileProgram() {
		String vert = "#version 330 core\n"
				+ "layout(location=0) in vec3 aPos;\n"
				+ "layout(location=1) in vec3 aNorm;\n"
				+ "layout(location=2) in vec2 aUv;\n"
				+ "layout(location=3) in vec4 aColor;\n"
				+ "uniform mat4 uMvp; uniform mat4 uModel;\n"
				+ "out vec3 vNorm; out vec2 vUv; out vec4 vColor;\n"
				+ "void main(){"
				+ " vNorm = normalize(mat3(uModel) * aNorm); vUv = aUv; vColor = aColor;"
				+ " gl_Position = uMvp * vec4(aPos,1.0); }\n"; // uMvp already includes model matrix
		String frag = "#version 330 core\n"
				+ "in vec3 vNorm; in vec2 vUv; in vec4 vColor;\n"
				+ "uniform sampler2D uTex; uniform int uUseTex; uniform int uAlphaTest; uniform int uUnlit;\n"
				+ "out vec4 oColor;\n"
				+ "void main(){ vec3 base = vColor.rgb;"
				+ " if(uUseTex==1){ vec4 t = texture(uTex, vUv); if(uAlphaTest==1 && t.a < 0.5) discard; base = t.rgb; }"
				+ " vec3 lightDir = normalize(vec3(0.45,0.8,0.35));"
				+ " float diff = length(vNorm) > 0.5 ? max(dot(normalize(vNorm), lightDir), 0.0) : 0.75;"
				+ " float lit = uUnlit==1 ? 1.0 : 0.5 + 0.5*diff; oColor = vec4(base*lit, 1.0); }\n";
		int vs = glCreateShader(GL_VERTEX_SHADER); glShaderSource(vs, vert); glCompileShader(vs);
		int fs = glCreateShader(GL_FRAGMENT_SHADER); glShaderSource(fs, frag); glCompileShader(fs);
		program = glCreateProgram();
		glAttachShader(program, vs); glAttachShader(program, fs); glLinkProgram(program);
		if (glGetProgrami(program, GL_LINK_STATUS) == 0)
			throw new RuntimeException("FP shader link failed: " + glGetProgramInfoLog(program));
		uMvp = glGetUniformLocation(program, "uMvp");
		uModel = glGetUniformLocation(program, "uModel");
		uUseTex = glGetUniformLocation(program, "uUseTex");
		uAlphaTest = glGetUniformLocation(program, "uAlphaTest");
		uUnlit = glGetUniformLocation(program, "uUnlit");
	}

	private Path modelsDir() {
		return Path.of(System.getProperty("jsettlers.bird3d.models", "sprite3d-pipeline/output/roman/graphics-glb"));
	}

	/** Cache key: only phase-2 building billboards use upscaled textures; everything else is original in all phases. */
	private String texKey(String baseName) {
		boolean bananaBuilding = baseName.startsWith("roman_building_") && FirstPersonRendererProvider.getGraphicsMode() == GraphicsMode.UPSCALED;
		return (bananaBuilding ? "up:" : "orig:") + baseName;
	}

	private Path spritePath(String baseName) {
		Path parent = modelsDir().getParent();
		// Upscaled (Banana) sprites are used ONLY for buildings in phase 2. Figures/items/piles/trees
		// are the game's original sprites in ALL phases (here: as billboards in the 3D view).
		if (parent != null) {
			String dir = null;
			if (baseName.startsWith("roman_figure_")) dir = "sprites_figures_nomat";
			else if (baseName.matches("roman_item_.*_c\\d+")) dir = "sprites_items_piles";
			else if (baseName.startsWith("roman_item_")) dir = "sprites_items";
			else if (baseName.startsWith("nature_")) dir = "sprites_nature";
			else if (baseName.startsWith("roman_building_") && FirstPersonRendererProvider.getGraphicsMode() != GraphicsMode.UPSCALED) dir = "sprites_buildings";
			if (dir != null) {
				Path orig = parent.resolve(dir).resolve(baseName + ".png");
				if (java.nio.file.Files.exists(orig)) return orig;
			}
		}
		// Banana (graphics-upscaled) fallback ONLY for phase-2 building billboards.
		// Non-building sprites never fall back to upscaled assets — missing original = not drawn.
		if (parent != null && baseName.startsWith("roman_building_") && FirstPersonRendererProvider.getGraphicsMode() == GraphicsMode.UPSCALED) {
			Path up = parent.resolve("graphics-upscaled").resolve(baseName + ".png");
			if (java.nio.file.Files.exists(up)) return up;
		}
		return modelsDir().resolve("sprites").resolve(baseName + ".png");
	}

	private Integer spriteTexture(String baseName) {
		String key = texKey(baseName);
		Integer cached = spriteTexCache.get(key);
		if (cached != null) return cached;
		try {
			BufferedImage img = ImageIO.read(spritePath(baseName).toFile());
			if (img == null) return null;
			int tex = glGenTextures();
			glBindTexture(GL_TEXTURE_2D, tex);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
			glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
			int w = img.getWidth(), h = img.getHeight();
			ByteBuffer px = BufferUtils.createByteBuffer(w * h * 4);
			for (int y = 0; y < h; y++)
				for (int x = 0; x < w; x++) {
					int argb = img.getRGB(x, y);
					px.put((byte) ((argb >> 16) & 0xFF)); px.put((byte) ((argb >> 8) & 0xFF));
					px.put((byte) (argb & 0xFF)); px.put((byte) ((argb >> 24) & 0xFF));
				}
			px.flip();
			glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, px);
			spriteTexCache.put(key, tex);
			spriteDimCache.put(key, new int[]{w, h});
			return tex;
		} catch (Exception e) {
			return null;
		}
	}

	private int quadVao() {
		if (quadVao != -1) return quadVao;
		quadVao = glGenVertexArrays();
		glBindVertexArray(quadVao);
		float[] pos = {-0.5f, 0, 0, 0.5f, 0, 0, 0.5f, 1, 0, -0.5f, 1, 0};
		float[] nor = {0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1};
		float[] uv = {0, 1, 1, 1, 1, 0, 0, 0};
		float[] col = new float[16]; java.util.Arrays.fill(col, 1f);
		upload(pos, 0, 3); upload(nor, 1, 3); upload(uv, 2, 2); upload(col, 3, 4);
		int ibo = glGenBuffers(); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
		IntBuffer ib = BufferUtils.createIntBuffer(6); ib.put(new int[]{0, 1, 2, 0, 2, 3}); ib.flip();
		glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
		glBindVertexArray(0);
		return quadVao;
	}

	private float spriteAspect(String baseName, float fallback) {
		String key = texKey(baseName);
		int[] d = spriteDimCache.get(key);
		if (d == null) { spriteTexture(baseName); d = spriteDimCache.get(key); }
		return d != null && d[1] > 0 ? (float) d[0] / d[1] : fallback;
	}

	/** Draw a sprite quad; mvp must already be proj*view*model. */
	private void drawSprite(String baseName, Matrix4f mvp, Matrix4f modelMat) {
		Integer tex = spriteTexture(baseName);
		if (tex == null) return;
		glUniformMatrix4fv(uModel, false, modelMat.get(direct16()));
		glUniformMatrix4fv(uMvp, false, mvp.get(direct16()));
		glUniform1i(uAlphaTest, 1);
		glUniform1i(uUnlit, 1);
		glBindVertexArray(quadVao());
		glActiveTexture(GL_TEXTURE0);
		glBindTexture(GL_TEXTURE_2D, tex);
		glUniform1i(uUseTex, 1);
		glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0);
		glUniform1i(uAlphaTest, 0);
		glUniform1i(uUnlit, 0);
	}

	/** Camera-facing billboard for an original nature sprite (stones, ore deposits) at a tile, exact px→world height. */
	private void drawNatureBillboard(String base, int tx, int ty, IGraphicsGrid map, Matrix4f proj, Matrix4f view, float heightScale) {
		spriteTexture(base);
		int[] d = spriteDimCache.get(texKey(base));
		if (d == null) return;
		float bh = d[1] / PX_PER_TILE * heightScale;
		float bw = bh * spriteAspect(base, 1f);
		float gz = terrainHeight(map, tx, ty);
		float fx = (float) Math.cos(yaw), fz = (float) Math.sin(yaw);
		float billboardYaw = (float) Math.atan2(-fx, -fz);
		Matrix4f mm = new Matrix4f().translate(tx + 0.5f, gz, ty + 0.5f).rotateY(billboardYaw).scale(bw, bh, 1);
		drawSprite(base, new Matrix4f(proj).mul(view).mul(mm), mm);
	}

	private static final String[] FP_FRAME_ORDER = {"south_east", "east", "north_east", "north_west", "west", "south_west"};

	/** Frame seen from the FP camera: rel=0 means the figure faces the camera (front frame). */
	private String fpFrameName(jsettlers.common.movable.EDirection dir, float ex, float ey) {
		float facing = (float) Math.atan2(dir.gridDeltaY, dir.gridDeltaX);
		float toCam = (float) Math.atan2(camY - ey, camX - ex);
		float rel = facing - toCam;
		while (rel > Math.PI) rel -= 2 * (float) Math.PI;
		while (rel < -Math.PI) rel += 2 * (float) Math.PI;
		int sector = (int) Math.floor((rel + Math.PI / 6) / (Math.PI / 3));
		sector = ((sector % 6) + 6) % 6;
		return FP_FRAME_ORDER[sector];
	}

	private void uploadModel() {
		modelVao = glGenVertexArrays();
		glBindVertexArray(modelVao);
		modelVboPos = upload(model.positions, 0, 3);
		if (model.normals != null) upload(model.normals, 1, 3);
		else upload(new float[model.positions.length], 1, 3);
		if (model.uvs != null) upload(model.uvs, 2, 2);
		else upload(new float[model.positions.length / 3 * 2], 2, 2);
		// constant white color attribute
		int colVbo = glGenBuffers(); glBindBuffer(GL_ARRAY_BUFFER, colVbo);
		float[] white = new float[model.positions.length / 3 * 4];
		java.util.Arrays.fill(white, 1f);
		FloatBuffer fb = BufferUtils.createFloatBuffer(white.length); fb.put(white); fb.flip();
		glBufferData(GL_ARRAY_BUFFER, fb, GL_STATIC_DRAW);
		glEnableVertexAttribArray(3); glVertexAttribPointer(3, 4, GL_FLOAT, false, 16, 0);
		modelIbo = glGenBuffers(); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, modelIbo);
		IntBuffer ib = BufferUtils.createIntBuffer(model.indices.length); ib.put(model.indices); ib.flip();
		glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
		modelIndexCount = model.indices.length;
		glBindVertexArray(0);
		// texture (NEAREST = pixel look)
		if (model.imageBytes != null) {
			try {
				BufferedImage img = ImageIO.read(new ByteArrayInputStream(model.imageBytes));
				if (img != null) {
					int tex = glGenTextures();
					glBindTexture(GL_TEXTURE_2D, tex);
					glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
					glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
					glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
					glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
					int w = img.getWidth(), h = img.getHeight();
					ByteBuffer px = BufferUtils.createByteBuffer(w * h * 4);
					for (int y = 0; y < h; y++)
						for (int x = 0; x < w; x++) {
							int argb = img.getRGB(x, y);
							px.put((byte) ((argb >> 16) & 0xFF)); px.put((byte) ((argb >> 8) & 0xFF));
							px.put((byte) (argb & 0xFF)); px.put((byte) ((argb >> 24) & 0xFF));
						}
					px.flip();
					glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, h, 0, GL_RGBA, GL_UNSIGNED_BYTE, px);
					modelTexture = tex;
				}
			} catch (Exception e) {
				System.err.println("[FP] texture upload failed: " + e);
			}
		}
	}

	private int upload(float[] data, int attrib, int size) {
		int vbo = glGenBuffers();
		glBindBuffer(GL_ARRAY_BUFFER, vbo);
		FloatBuffer fb = BufferUtils.createFloatBuffer(data.length); fb.put(data); fb.flip();
		glBufferData(GL_ARRAY_BUFFER, fb, GL_STATIC_DRAW);
		glEnableVertexAttribArray(attrib);
		glVertexAttribPointer(attrib, size, GL_FLOAT, false, size * 4, 0);
		return vbo;
	}

	/** JOML Unsafe mem access requires a DIRECT FloatBuffer (heap buffers segfault). */
	private static FloatBuffer direct16() {
		FloatBuffer buf = BufferUtils.createFloatBuffer(16);
		return buf;
	}

	private void renderFrame(IGraphicsGrid map, int width, int height) {
		// Phase 4 + mayor targeted: the camera is the mayor (POV) — WASD moves him, not a free camera.
		boolean mayorPov = FirstPersonRendererProvider.getGraphicsMode().isFirstPerson3D() && FirstPersonRendererProvider.isMayorTargeted() && FirstPersonRendererProvider.hasMayor();
		if (mayorPov) {
			camX = FirstPersonRendererProvider.getMayorX();
			camY = FirstPersonRendererProvider.getMayorY();
		}
		updateHeldMovement();
		// Dynamic terrain patch: recenter around the camera when it leaves the inner area
		// (forests/sea/stones beyond the initial patch become visible while walking).
		if (Math.abs(camX - terrainCx) > 12 || Math.abs(camY - terrainCy) > 12) {
			terrainCx = Math.round(camX);
			terrainCy = Math.round(camY);
			buildTerrain(map);
		}
		// Keep eye on terrain; in the mayor POV the eye is at settler head height (~0.92 tiles), not the free-camera height.
		float eyeY = terrainHeight(map, Math.round(camX), Math.round(camY)) + (mayorPov ? 0.92f : EYE_HEIGHT);
		Vector3f eye = new Vector3f(camX, eyeY, camY);
		Vector3f dir = new Vector3f((float) Math.cos(yaw) * (float) Math.cos(pitch), (float) Math.sin(pitch),
				(float) Math.sin(yaw) * (float) Math.cos(pitch));
		Vector3f target = new Vector3f(eye).add(dir);
		float aspect = Math.max(1, height) / (float) Math.max(1, width);
		aspect = 1f / aspect;
		Matrix4f proj = new Matrix4f().perspective((float) Math.toRadians(68), aspect, 0.1f, 300f);
		Matrix4f view = new Matrix4f().lookAt(eye, target, new Vector3f(0, 1, 0));

		glViewport(0, 0, width, height);
		glClearColor(0.55f, 0.72f, 0.92f, 1f);
		glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
		glEnable(GL_DEPTH_TEST);
		glUseProgram(program);

		// terrain (landscape atlas texture if available, else vertex colors)
		if (terrainTexture != -1) {
			glActiveTexture(GL_TEXTURE0);
			glBindTexture(GL_TEXTURE_2D, terrainTexture);
			glUniform1i(uUseTex, 1);
		} else {
			glUniform1i(uUseTex, 0);
		}
		Matrix4f identity = new Matrix4f();
		glUniformMatrix4fv(uMvp, false, new Matrix4f(proj).mul(view).mul(identity).get(direct16()));
		glUniformMatrix4fv(uModel, false, identity.get(direct16()));
		glBindVertexArray(terrainVao);
		glDrawElements(GL_TRIANGLES, terrainIndexCount, GL_UNSIGNED_INT, 0);

		// ALL finished buildings inside the terrain patch, as 3D models at their real
		// tile positions (the bird-view sprite pass is bypassed in FP mode, so other
		// houses would otherwise be missing entirely).
		float modelYaw = Float.parseFloat(System.getProperty("jsettlers.fp.modelYawDeg", "0"));
		boolean drewPrimaryViaCache = false;
		int minTx = Math.max(0, terrainCx - TERRAIN_RADIUS), maxTx = Math.min(map.getWidth() - 1, terrainCx + TERRAIN_RADIUS);
		int minTy = Math.max(0, terrainCy - TERRAIN_RADIUS), maxTy = Math.min(map.getHeight() - 1, terrainCy + TERRAIN_RADIUS);
		for (int ty = minTy; ty <= maxTy; ty++) {
			for (int tx = minTx; tx <= maxTx; tx++) {
				IMapObject o = map.getVisibleMapObjectsAt(tx, ty);
				while (o != null) {
					if (o.getObjectType() == EMapObjectType.BUILDING && o instanceof IBuilding) {
						IBuilding b = (IBuilding) o;
						if (b.getStateProgress() >= 0.99f && b.getBuildingVariant() != null) {
							if (FirstPersonRendererProvider.getGraphicsMode() == GraphicsMode.UPSCALED) {
								// Upscaled mode: building as camera-facing billboard sprite (no GLB).
								float[] fp = footprints().get(b.getBuildingVariant().getType().name().toLowerCase(Locale.ROOT));
								float ox = fp != null ? (fp[0] + fp[1]) / 2f : 0f;
								float oy = fp != null ? (fp[2] + fp[3]) / 2f : 0f;
								float gz = terrainHeight(map, Math.round(tx + ox), Math.round(ty + oy));
								String base = "roman_building_" + b.getBuildingVariant().getType().name().toLowerCase(Locale.ROOT);
								if (origBuildingSizes == null) origBuildingSizes = origSizes("building_sizes.tsv");
								int[] bsz = origBuildingSizes.get(base);
								float bh = (bsz != null ? bsz[1] / 45f : 2.2f)
										* Float.parseFloat(System.getProperty("jsettlers.fp.buildingSpriteScale", "1.0"));
								float bw = bh * spriteAspect(base, 1.1f);
								float fx2 = (float) Math.cos(yaw), fz2 = (float) Math.sin(yaw);
								float billboardYaw = (float) Math.atan2(-fx2, -fz2);
								Matrix4f mm = new Matrix4f().translate(tx + 0.5f + ox, gz, ty + 0.5f + oy)
										.rotateY(billboardYaw)
										.scale(bw, bh, 1);
								drawSprite(base, new Matrix4f(proj).mul(view).mul(mm), mm);
								if (tx == buildingX && ty == buildingY) drewPrimaryViaCache = true;
							}
							LoadedTypeModel lm = FirstPersonRendererProvider.getGraphicsMode().usesGlbBuildings() ? loadTypeModel(b.getBuildingVariant().getCivilisation(), b.getBuildingVariant().getType()) : null;
							if (lm != null) {
								// Scale/anchor from the building's blocked-tile footprint (original map proportions)
								float[] fp = footprints().get(b.getBuildingVariant().getType().name().toLowerCase(Locale.ROOT));
								float ox = fp != null ? (fp[0] + fp[1]) / 2f : 0f;
								float oy = fp != null ? (fp[2] + fp[3]) / 2f : 0f;
								float sc = fp != null ? (fp[1] - fp[0] + 1) / 2f : 1f;
								float gz = terrainHeight(map, Math.round(tx + ox), Math.round(ty + oy));
								Matrix4f modelMat = new Matrix4f()
										.translate(tx + 0.5f + ox, gz, ty + 0.5f + oy)
										.rotateY((float) Math.toRadians(modelYaw))
										.scale(sc);
								glUniformMatrix4fv(uModel, false, modelMat.get(direct16()));
								glUniformMatrix4fv(uMvp, false, new Matrix4f(proj).mul(view).mul(modelMat).get(direct16()));
								glBindVertexArray(lm.vao);
								if (lm.texture != -1) {
									glActiveTexture(GL_TEXTURE0);
									glBindTexture(GL_TEXTURE_2D, lm.texture);
									glUniform1i(uUseTex, 1);
								} else {
									glUniform1i(uUseTex, 0);
								}
								glDrawElements(GL_TRIANGLES, lm.indexCount, GL_UNSIGNED_INT, 0);
								if (tx == buildingX && ty == buildingY) drewPrimaryViaCache = true;
							}
						}
					}
					o = o.getNextObject();
				}
			}
		}
		// Fallback: configured single GLB for the primary building if no per-type model exists.
		if (FirstPersonRendererProvider.getGraphicsMode().usesGlbBuildings() && !drewPrimaryViaCache && model != null && Math.abs(buildingX - terrainCx) <= TERRAIN_RADIUS && Math.abs(buildingY - terrainCy) <= TERRAIN_RADIUS) {
			float[] fp = buildingType != null ? footprints().get(buildingType.name().toLowerCase(Locale.ROOT)) : null;
			float ox = fp != null ? (fp[0] + fp[1]) / 2f : 0f;
			float oy = fp != null ? (fp[2] + fp[3]) / 2f : 0f;
			float sc = fp != null ? (fp[1] - fp[0] + 1) / 2f : 1f;
			float gz = terrainHeight(map, Math.round(buildingX + ox), Math.round(buildingY + oy));
			Matrix4f modelMat = new Matrix4f()
					.translate(buildingX + 0.5f + ox, gz, buildingY + 0.5f + oy)
					.rotateY((float) Math.toRadians(modelYaw))
					.scale(sc);
			glUniformMatrix4fv(uModel, false, modelMat.get(direct16()));
			glUniformMatrix4fv(uMvp, false, new Matrix4f(proj).mul(view).mul(modelMat).get(direct16()));
			glBindVertexArray(modelVao);
			if (modelTexture != -1) {
				glActiveTexture(GL_TEXTURE0);
				glBindTexture(GL_TEXTURE_2D, modelTexture);
				glUniform1i(uUseTex, 1);
			} else {
				glUniform1i(uUseTex, 0);
			}
			glDrawElements(GL_TRIANGLES, modelIndexCount, GL_UNSIGNED_INT, 0);
		}

		// Figures and item stacks in the patch (real positions, interpolated for walkers)
		for (int ty = minTy; ty <= maxTy; ty++) {
			for (int tx = minTx; tx <= maxTx; tx++) {
				jsettlers.common.movable.IGraphicsMovable mv = map.getMovableAt(tx, ty);
				if (mv != null && !mv.getMovableType().isShip() && mv.getPlayer() != null
						&& mv.getPlayer().getCivilisation() == jsettlers.common.player.ECivilisation.ROMAN) {
					float ex = tx, ey = ty;
					float eh = terrainHeight(map, tx, ty);
					if (mv.getAction() == jsettlers.common.movable.EMovableAction.WALKING) {
						jsettlers.common.movable.EDirection inv = mv.getDirection().getInverseDirection();
						float f = 1f - mv.getMoveProgress();
						ex += inv.gridDeltaX * f;
						ey += inv.gridDeltaY * f;
						eh = terrainHeight(map, Math.round(ex), Math.round(ey));
					}
					// Upright billboard sprite; frame depends on facing relative to the camera.
					String base = "roman_figure_" + mv.getMovableType().name().toLowerCase(Locale.ROOT) + "_" + fpFrameName(mv.getDirection(), ex + 0.5f, ey + 0.5f);
					if (mv.getAction() == jsettlers.common.movable.EMovableAction.WALKING) {
						int phase = ((int) (mv.getMoveProgress() * 2) + (mv.isRightstep() ? 1 : 0)) & 1;
						String walkBase = base + "_walk" + phase;
						if (java.nio.file.Files.exists(spritePath(walkBase))) base = walkBase;
					}
					float fhProp = Float.parseFloat(System.getProperty("jsettlers.fp.figureSpriteHeight", "0"));
					int[] origFsz = origFigureSize(base);
					float fh = fhProp > 0 ? fhProp : (origFsz != null ? origFsz[1] / PX_PER_TILE : 1f)
							* Float.parseFloat(System.getProperty("jsettlers.fp.figureSpriteScale", "1.0"));
					float fw = fh * spriteAspect(base, 0.62f);
					float fx2 = (float) Math.cos(yaw), fz2 = (float) Math.sin(yaw);
					float billboardYaw = (float) Math.atan2(-fx2, -fz2);
					Matrix4f mm = new Matrix4f().translate(ex + 0.5f, eh, ey + 0.5f)
							.rotateY(billboardYaw)
							.scale(fw, fh, 1);
					drawSprite(base, new Matrix4f(proj).mul(view).mul(mm), mm);
					// Carried material overlay in front of the figure (only when actually carrying).
					jsettlers.common.material.EMaterialType carried = mv.getMaterial();
					if (carried != null && carried != jsettlers.common.material.EMaterialType.NO_MATERIAL
							&& mv.getAction() == jsettlers.common.movable.EMovableAction.WALKING) {
						String ibase = "roman_item_" + carried.name().toLowerCase(Locale.ROOT);
						if (java.nio.file.Files.exists(spritePath(ibase))) {
							if (origItemSizes == null) origItemSizes = origSizes("item_sizes.tsv");
							int[] isz2 = origItemSizes.get(ibase);
							float ih = (isz2 != null ? isz2[1] / PX_PER_TILE : 0.5f) * 0.85f;
							float iw = ih * spriteAspect(ibase, 1.2f);
							float dxc = camX - (ex + 0.5f), dyc = camY - (ey + 0.5f);
							float len = (float) Math.sqrt(dxc * dxc + dyc * dyc);
							float ox2 = len > 0.01f ? dxc / len * 0.28f : 0f;
							float oy2 = len > 0.01f ? dyc / len * 0.28f : 0f;
							Matrix4f im = new Matrix4f().translate(ex + 0.5f + ox2, eh + fh * 0.32f, ey + 0.5f + oy2)
									.rotateY(billboardYaw)
									.scale(iw, ih, 1);
							drawSprite(ibase, new Matrix4f(proj).mul(view).mul(im), im);
						}
					}
				}
				IMapObject so = map.getVisibleMapObjectsAt(tx, ty);
				while (so != null) {
					if (so.getObjectType() == EMapObjectType.TREE_ADULT || so.getObjectType() == EMapObjectType.TREE_GROWING) { // FP keeps GLB trees (no 2D fallback in FP)
						float prog = so.getObjectType() == EMapObjectType.TREE_ADULT ? 1f : so.getStateProgress();
						if (prog >= 0.33f) {
							int tt = (tx + tx / 5 + ty / 3 + ty + ty / 7) % 7;
							String base = prog >= 0.99f ? "nature_tree_" + tt : (prog >= 0.66f ? "nature_tree_medium" : "nature_tree_small");
							{
								float gz = terrainHeight(map, tx, ty);
								// Height from the sprite's own pixel height (exact px→world), growth-stage factor for small/medium.
								spriteTexture(base);
								int[] tdims = spriteDimCache.get(texKey(base));
								float stage = prog >= 0.99f ? 1f : prog >= 0.66f ? 0.7f : 0.45f;
								float th = (tdims != null ? tdims[1] / PX_PER_TILE : 3.0f) * stage;
								float twd = th * spriteAspect(base, 0.8f);
								float fx2 = (float) Math.cos(yaw), fz2 = (float) Math.sin(yaw);
								float billboardYaw = (float) Math.atan2(-fx2, -fz2);
								Matrix4f mm = new Matrix4f().translate(tx + 0.5f, gz, ty + 0.5f)
										.rotateY(billboardYaw)
										.scale(twd, th, 1);
								drawSprite(base, new Matrix4f(proj).mul(view).mul(mm), mm);
							}
							LoadedTypeModel lm = null; // trees are billboards in FP (GLB tree textures have alpha artifacts)
							if (lm != null) {
								float gz = terrainHeight(map, tx, ty);
								float treeScale = Float.parseFloat(System.getProperty("jsettlers.fp.treeScale", "2.2"));
								Matrix4f mm = new Matrix4f().translate(tx + 0.5f, gz, ty + 0.5f)
										.rotateY((float) Math.toRadians(tt * 51.0))
										.scale(treeScale);
								glUniformMatrix4fv(uModel, false, mm.get(direct16()));
								glUniformMatrix4fv(uMvp, false, new Matrix4f(proj).mul(view).mul(mm).get(direct16()));
								glBindVertexArray(lm.vao);
								if (lm.texture != -1) {
									glActiveTexture(GL_TEXTURE0);
									glBindTexture(GL_TEXTURE_2D, lm.texture);
									glUniform1i(uUseTex, 1);
								} else {
									glUniform1i(uUseTex, 0);
								}
								glDrawElements(GL_TRIANGLES, lm.indexCount, GL_UNSIGNED_INT, 0);
							}
						}
					} else if (so.getObjectType() == EMapObjectType.STONE || so.getObjectType() == EMapObjectType.CUT_OFF_STONE) {
						// Field stones: original OBJECTS sequence 31 (12 frames; index = 11 - remaining, as in drawStones).
						int available = so.getObjectType() == EMapObjectType.CUT_OFF_STONE ? 0 : (int) so.getStateProgress();
						int idx = Math.max(0, Math.min(11, 11 - available));
						drawNatureBillboard("nature_stone_" + idx, tx, ty, map, proj, view, 1f);
					} else if (so.getObjectType() == EMapObjectType.FOUND_COAL || so.getObjectType() == EMapObjectType.FOUND_GEMSTONE
							|| so.getObjectType() == EMapObjectType.FOUND_GOLD || so.getObjectType() == EMapObjectType.FOUND_IRON
							|| so.getObjectType() == EMapObjectType.FOUND_BRIMSTONE || so.getObjectType() == EMapObjectType.FOUND_NOTHING) {
						// Ore deposits on mountains: original sequences 94-99 (2 frames; index by progress halves, as drawByProgress).
						String kind = "nothing";
						if (so.getObjectType() == EMapObjectType.FOUND_COAL) kind = "coal";
						else if (so.getObjectType() == EMapObjectType.FOUND_GEMSTONE) kind = "gemstone";
						else if (so.getObjectType() == EMapObjectType.FOUND_GOLD) kind = "gold";
						else if (so.getObjectType() == EMapObjectType.FOUND_IRON) kind = "iron";
						else if (so.getObjectType() == EMapObjectType.FOUND_BRIMSTONE) kind = "brimstone";
						int idx = so.getStateProgress() < 0.5f ? 0 : 1;
						drawNatureBillboard("nature_found_" + kind + "_" + idx, tx, ty, map, proj, view, 1f);
					} else if (so.getObjectType() == EMapObjectType.STACK_OBJECT && so instanceof jsettlers.common.mapobject.IStackMapObject) {
						jsettlers.common.mapobject.IStackMapObject st = (jsettlers.common.mapobject.IStackMapObject) so;
						if (st.getSize() > 0 && st.getMaterialType().getStackIndex() > 0) {
							float gz = terrainHeight(map, tx, ty);
							// Stacks always use the original sprites (all phases); no GLB/upscaled item exceptions.
							boolean glbItem = false;
							int stackCount = Math.min(st.getSize(), 12);
							if (!glbItem && stackCount >= 2) {
								String pileBase0 = "roman_item_" + st.getMaterialType().name().toLowerCase(Locale.ROOT);
								String pileFound = null;
								for (int c = stackCount; c >= 2; c--) {
									if (java.nio.file.Files.exists(spritePath(pileBase0 + "_c" + c))) { pileFound = pileBase0 + "_c" + c; break; }
								}
								if (pileFound != null) {
									if (origPileSizes == null) origPileSizes = origSizes("pile_sizes.tsv");
									int[] psz = origPileSizes.get(pileFound);
									float ph = (psz != null ? psz[1] / PX_PER_TILE : 0.6f) * Float.parseFloat(System.getProperty("jsettlers.fp.itemSpriteScale", "1.0"));
									float pw = ph * spriteAspect(pileFound, 1.4f);
									float fx2 = (float) Math.cos(yaw), fz2 = (float) Math.sin(yaw);
									float billboardYaw = (float) Math.atan2(-fx2, -fz2);
									Matrix4f mm = new Matrix4f().translate(tx + 0.5f, gz, ty + 0.5f)
											.rotateY(billboardYaw)
											.scale(pw, ph, 1);
									drawSprite(pileFound, new Matrix4f(proj).mul(view).mul(mm), mm);
									stackCount = 0;
								}
							}
							for (int ci = 0; ci < stackCount; ci++) {
								float gx = ((ci % 4) - 1.5f) * 0.18f;
								float gy = ((ci / 4) - 0.5f) * 0.18f;
							if (glbItem) {
								LoadedTypeModel lm = loadModelFile("roman_item_" + st.getMaterialType().name().toLowerCase(Locale.ROOT));
								if (lm != null) {
									Matrix4f mm = new Matrix4f().translate(tx + 0.5f + gx, gz, ty + 0.5f + gy)
											.rotateY((float) Math.toRadians(modelYaw));
									glUniformMatrix4fv(uModel, false, mm.get(direct16()));
									glUniformMatrix4fv(uMvp, false, new Matrix4f(proj).mul(view).mul(mm).get(direct16()));
									glBindVertexArray(lm.vao);
									if (lm.texture != -1) {
										glActiveTexture(GL_TEXTURE0);
										glBindTexture(GL_TEXTURE_2D, lm.texture);
										glUniform1i(uUseTex, 1);
									} else {
										glUniform1i(uUseTex, 0);
									}
									glDrawElements(GL_TRIANGLES, lm.indexCount, GL_UNSIGNED_INT, 0);
								}
							} else {
								// Weapons/tools lie flat on the ground as 3D sprites.
								String base = "roman_item_" + st.getMaterialType().name().toLowerCase(Locale.ROOT);
								float iwProp = Float.parseFloat(System.getProperty("jsettlers.fp.itemSpriteWidth", "0"));
								if (origItemSizes == null) origItemSizes = origSizes("item_sizes.tsv");
								int[] isz = origItemSizes.get(base);
								float ih = iwProp > 0 ? iwProp / spriteAspect(base, 1.4f) : (isz != null ? isz[1] / PX_PER_TILE : 0.5f)
										* Float.parseFloat(System.getProperty("jsettlers.fp.itemSpriteScale", "1.0"));
								float iw = ih * spriteAspect(base, 1.4f);
								float fx2 = (float) Math.cos(yaw), fz2 = (float) Math.sin(yaw);
								float billboardYaw = (float) Math.atan2(-fx2, -fz2);
								Matrix4f mm = new Matrix4f().translate(tx + 0.5f + gx, gz, ty + 0.5f + gy)
										.rotateY(billboardYaw)
										.scale(iw * 0.85f, ih * 0.85f, 1);
								drawSprite(base, new Matrix4f(proj).mul(view).mul(mm), mm);
							}
							}
						}
					}
					so = so.getNextObject();
				}
			}
		}
		// Mayor body: visible as a billboard in the free FP camera, hidden in his own POV (camera == mayor).
		if (FirstPersonRendererProvider.hasMayor()
				&& !(FirstPersonRendererProvider.getGraphicsMode().isFirstPerson3D() && FirstPersonRendererProvider.isMayorTargeted())) {
			float mx2 = FirstPersonRendererProvider.getMayorX();
			float my2 = FirstPersonRendererProvider.getMayorY();
			if (Math.abs(mx2 - terrainCx) <= TERRAIN_RADIUS + 2 && Math.abs(my2 - terrainCy) <= TERRAIN_RADIUS + 2) {
				String base = "roman_figure_pioneer_" + fpFrameName(jsettlers.common.movable.EDirection.SOUTH_EAST, mx2, my2);
				int[] mfsz = origFigureSize(base);
				float mfh = mfsz != null ? mfsz[1] / PX_PER_TILE : 1f;
				float mfw = mfh * spriteAspect(base, 0.62f);
				float mgz = terrainHeight(map, Math.round(mx2), Math.round(my2));
				float ffx = (float) Math.cos(yaw), ffz = (float) Math.sin(yaw);
				float mYaw = (float) Math.atan2(-ffx, -ffz);
				Matrix4f mm2 = new Matrix4f().translate(mx2, mgz, my2).rotateY(mYaw).scale(mfw, mfh, 1);
				drawSprite(base, new Matrix4f(proj).mul(view).mul(mm2), mm2);
			}
		}
		glBindVertexArray(0);
		glUseProgram(0);
		GL11.glFinish();

		frames++;
		String shot = System.getProperty("jsettlers.fp.screenshot");
		if (shot != null && !screenshotDone && frames >= 8) {
			writeScreenshot(shot, width, height);
			screenshotDone = true;
		}
	}

	private void writeScreenshot(String path, int width, int height) {
		try {
			ByteBuffer buf = BufferUtils.createByteBuffer(width * height * 4);
			glPixelStorei(GL_PACK_ALIGNMENT, 1);
			glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, buf);
			BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
			for (int y = 0; y < height; y++) {
				int srcY = height - 1 - y;
				for (int x = 0; x < width; x++) {
					int p = (srcY * width + x) * 4;
					int r = buf.get(p) & 0xFF, g = buf.get(p + 1) & 0xFF, b = buf.get(p + 2) & 0xFF, a = buf.get(p + 3) & 0xFF;
					img.setRGB(x, y, (a << 24) | (r << 16) | (g << 8) | b);
				}
			}
			File out = new File(path);
			out.getParentFile().mkdirs();
			ImageIO.write(img, "PNG", out);
			System.out.println("[FP] screenshot written to " + path);
		} catch (Exception e) {
			System.err.println("[FP] screenshot failed: " + e);
		}
	}

	@Override
	public boolean handleKey(String keyCode) {
		if (keyCode == null) return false;
		String k = keyCode.toLowerCase(Locale.ROOT);
		// Movement keys latch as "held" — actual motion happens per frame in updateHeldMovement()
		// until onKeyReleased clears the latch (the event system sends no key-repeat).
		if (k.equals("w") || k.equals("arrowup") || k.equals("up")
				|| k.equals("s") || k.equals("arrowdown") || k.equals("down")
				|| k.equals("a") || k.equals("arrowleft") || k.equals("left")
				|| k.equals("d") || k.equals("arrowright") || k.equals("right")) {
			heldKey = k;
			return true;
		}
		return false;
	}

	@Override
	public boolean onKeyReleased(String keyCode) {
		if (keyCode != null && heldKey != null && heldKey.equalsIgnoreCase(keyCode)) {
			heldKey = null;
			return true;
		}
		return false;
	}

	/** Applies held-key movement for one frame (delta-time based, so holding W walks continuously). */
	private void updateHeldMovement() {
		long now = System.nanoTime();
		float dt = lastFrameNanos == 0 ? 0f : Math.min(0.1f, (now - lastFrameNanos) / 1e9f);
		lastFrameNanos = now;
		if (heldKey == null || dt <= 0) return;
		float speed = Float.parseFloat(System.getProperty("jsettlers.fp.moveSpeed", "3.2")); // tiles/second
		float step = speed * dt;
		float fx = (float) Math.cos(yaw), fz = (float) Math.sin(yaw);
		float rx = -fz, rz = fx;
		float dx = 0, dz = 0;
		String k = heldKey;
		if (k.equals("w") || k.equals("arrowup") || k.equals("up")) { dx += fx * step; dz += fz * step; }
		else if (k.equals("s") || k.equals("arrowdown") || k.equals("down")) { dx -= fx * step; dz -= fz * step; }
		else if (k.equals("a") || k.equals("arrowleft") || k.equals("left")) { dx -= rx * step; dz -= rz * step; if (k.startsWith("arrow")) yaw += 1.8f * dt; }
		else if (k.equals("d") || k.equals("arrowright") || k.equals("right")) { dx += rx * step; dz += rz * step; if (k.startsWith("arrow")) yaw -= 1.8f * dt; }
		camX += dx;
		camY += dz;
		if (mapWidth > 0 && mapHeight > 0) {
			camX = Math.max(0.5f, Math.min(mapWidth - 0.5f, camX));
			camY = Math.max(0.5f, Math.min(mapHeight - 0.5f, camY));
		} else {
			camX = Math.max(buildingX - TERRAIN_RADIUS + 2, Math.min(buildingX + TERRAIN_RADIUS + 2, camX));
			camY = Math.max(buildingY - TERRAIN_RADIUS + 2, Math.min(buildingY + TERRAIN_RADIUS + 2, camY));
		}
		// Phase 4 + targeted mayor: WASD walks the mayor through the village (camera follows as his POV).
		if (FirstPersonRendererProvider.getGraphicsMode().isFirstPerson3D() && FirstPersonRendererProvider.isMayorTargeted()) {
			FirstPersonRendererProvider.setMayorPosition(camX, camY);
		}
	}

	@Override
	public void onMouseMoved(float x, float y) {
		if (lastMouseX >= 0) {
			float dx = x - lastMouseX, dy = y - lastMouseY;
			yaw -= dx * 0.0032f;
			pitch -= dy * 0.0032f;
			pitch = Math.max(-1.2f, Math.min(1.2f, pitch));
		}
		lastMouseX = x; lastMouseY = y;
	}
}
