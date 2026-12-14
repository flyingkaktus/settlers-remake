package jsettlers.main.swing.firstperson;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.imageio.ImageIO;

import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

import go.graphics.GLDrawContext;
import go.graphics.swing.opengl.LWJGLDrawContext;
import jsettlers.common.buildings.EBuildingType;
import jsettlers.common.buildings.IBuilding;
import jsettlers.common.buildings.IBuildingOccupier;
import jsettlers.common.buildings.OccupierPlace;
import jsettlers.common.CommonConstants;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.mapobject.EMapObjectType;
import jsettlers.common.mapobject.IMapObject;
import jsettlers.common.movable.ESoldierClass;
import jsettlers.common.movable.IGraphicsMovable;
import jsettlers.common.player.ECivilisation;
import jsettlers.common.position.FloatRectangle;
import jsettlers.graphics.image.Image;
import jsettlers.graphics.map.MapDrawContext;
import jsettlers.graphics.map.draw.DrawConstants;
import jsettlers.graphics.map.draw.ECommonLinkType;
import jsettlers.graphics.map.draw.ImageLinkMap;
import jsettlers.graphics.map.draw.ImageProvider;
import jsettlers.graphics.map.draw.MapObjectDrawer;
import jsettlers.graphics.map.draw.settlerimages.SettlerImageMap;
import jsettlers.graphics.map.firstperson.FirstPersonRendererProvider;
import jsettlers.graphics.map.firstperson.GraphicsMode;
import jsettlers.graphics.map.firstperson.IBird3DRenderer;

/**
 * Draws Roman buildings as textured GLB models in the normal isometric bird view
 * (prototype phase 1 of the 3D renderer rebuild). Models are anchored at the same
 * screen position the building sprite would occupy (game draw-space transform),
 * then rotated/scaled in screen space — matching the game's fixed affine
 * projection. Tunable via -Djsettlers.bird3d.yawDeg/pitchDeg/scaleMul/dxTiles/dyTiles.
 */
public final class LwjglBird3DRenderer implements IBird3DRenderer {

	private final Path modelsDir;
	private final Map<EBuildingType, LoadedModel> cache = new HashMap<>();
	private Map<String, float[]> footprints;

	private Map<String, float[]> footprints() {
		if (footprints != null) return footprints;
		footprints = new HashMap<>();
		try {
			for (String line : Files.readAllLines(modelsDir.resolve("footprints.tsv"))) {
				String[] p = line.split("\t");
				if (p.length == 5) footprints.put(p[0], new float[]{Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[4])});
			}
		} catch (Exception ignored) {
		}
		return footprints;
	}
	private int program = -1, uMvp = -1, uModel = -1, uUseTex = -1, uAlphaTest = -1, uUnlit = -1, uUseTorso = -1, uTorsoColor = -1;
	private int uVisibility;
	private int quadVao = -1;
	private int mayorLabelTex = -1, mayorLabelW, mayorLabelH;
	private final LiveSettlerTextureCache liveSettlers = new LiveSettlerTextureCache();
	private final Map<String, Integer> spriteTexCache = new HashMap<>();
	private final Map<String, int[]> spriteDimCache = new HashMap<>();
	private Map<String, int[]> origFigureSizes;
	private Map<String, int[]> origBuildingSizes;
	private Map<String, int[]> origItemSizes;
	private Map<String, int[]> origPileSizes;

	/** Original pixel sizes (name -> [w,h]) from graphics-upscaled/*_sizes.tsv, so upscaled sprites keep original proportions. */
	private Map<String, int[]> origSizes(String file, Map<String, int[]> cache) {
		if (cache != null) return cache;
		Map<String, int[]> map = new HashMap<>();
		try {
			Path parent = modelsDir.getParent();
			Path p = parent != null ? parent.resolve("graphics-upscaled").resolve(file) : null;
			if (p != null && Files.exists(p)) {
				for (String line : Files.readAllLines(p)) {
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
		if (origFigureSizes == null) origFigureSizes = origSizes("figure_sizes.tsv", null);
		String key = base.replaceAll("_walk[01]$", "");
		return origFigureSizes.get(key);
	}
	private Map<String, float[]> origBuildingAnchors;

	/** Anchor fractions (fx, fy from top-left of trimmed sprite) from GFX offsets (building_anchors.tsv). */
	private float[] origBuildingAnchor(String base) {
		if (origBuildingAnchors == null) {
			origBuildingAnchors = new HashMap<>();
			try {
				Path parent = modelsDir.getParent();
				Path f = parent != null ? parent.resolve("graphics-upscaled").resolve("building_anchors.tsv") : null;
				if (f != null && Files.exists(f)) {
					for (String line : Files.readAllLines(f)) {
						String[] parts = line.split("\t");
						if (parts.length == 3 && !"name".equals(parts[0])) {
							float fx = Math.max(0f, Math.min(1f, Float.parseFloat(parts[1])));
							float fy = Math.max(0f, Math.min(1f, Float.parseFloat(parts[2])));
							origBuildingAnchors.put(parts[0], new float[]{fx, fy});
						}
					}
				}
			} catch (Exception ignored) {
			}
		}
		float[] a = origBuildingAnchors.get(base);
		return a != null ? a : new float[]{0.5f, 0.85f};
	}

	private boolean initFailed = false;
	private boolean loggedOnce = false;

	private static final class LoadedModel {
		int vao, indexCount, texture = -1;
		BuildingPlacement placement;
		BuildingOccupiers occupiers;
	}

	public LwjglBird3DRenderer(Path modelsDir) {
		this.modelsDir = modelsDir;
	}

	private Path modelPath(EBuildingType type) {
		return modelsDir.resolve("roman_building_" + type.name().toLowerCase(Locale.ROOT) + ".glb");
	}

	@Override
	public boolean hasModel(ECivilisation civilisation, EBuildingType type) {
		// Phases 3+4 (GLB/GLB3D): building GLB replaces the sprite. Phase 2 (UPSCALED): banana building sprite replaces it.
		if (civilisation != ECivilisation.ROMAN) return false;
		GraphicsMode mode = FirstPersonRendererProvider.getGraphicsMode();
		if (mode.usesGlbBuildings()) return Files.exists(modelPath(type));
		if (mode == GraphicsMode.UPSCALED) return spriteExists("roman_building_" + type.name().toLowerCase(Locale.ROOT));
		return false;
	}

	private Path figurePath(jsettlers.common.movable.IGraphicsMovable movable) {
		return modelsDir.resolve("roman_figure_" + movable.getMovableType().name().toLowerCase(Locale.ROOT) + ".glb");
	}

	private Path itemPath(jsettlers.common.material.EMaterialType material) {
		return modelsDir.resolve("roman_item_" + material.name().toLowerCase(Locale.ROOT) + ".glb");
	}

	/** Sprite PNG for a base name: graphics-upscaled/ (current), legacy models/sprites/ or sprites_banana_all/. */
	private Path spritePath(String baseName) {
		Path parent = modelsDir.getParent();
		// Figures/items/nature (only the mayor avatar + marker are drawn here) always use the original
		// sprite exports in all phases; upscaled Banana sprites are only for phase-2 buildings below.
		if (parent != null) {
			String dir = null;
			if (baseName.startsWith("roman_figure_")) dir = "sprites_figures_nomat";
			else if (baseName.matches("roman_item_.*_c\\d+")) dir = "sprites_items_piles";
			else if (baseName.startsWith("roman_item_")) dir = "sprites_items";
			else if (baseName.startsWith("nature_")) dir = "sprites_nature";
			if (dir != null) {
				Path orig = parent.resolve(dir).resolve(baseName + ".png");
				if (Files.exists(orig)) return orig;
			}
		}
		// Banana (graphics-upscaled) fallback ONLY for phase-2 buildings.
		// Non-building sprites never fall back to upscaled assets — missing original = not drawn.
		if (parent != null && baseName.startsWith("roman_building_")) {
			Path up = parent.resolve("graphics-upscaled").resolve(baseName + ".png");
			if (Files.exists(up)) return up;
		}
		return modelsDir.resolve("sprites").resolve(baseName + ".png");
	}

	private boolean spriteExists(String baseName) {
		return Files.exists(spritePath(baseName));
	}

	static boolean isGlbItem(jsettlers.common.material.EMaterialType material) {
		return material == jsettlers.common.material.EMaterialType.IRON || material == jsettlers.common.material.EMaterialType.COAL;
	}

	@Override
	public boolean hasFigureModel(jsettlers.common.movable.IGraphicsMovable movable) {
		// Phases 2–4: figures always use the original 2D sprites (2D pass in bird view,
		// original-sprite billboards in the phase-4 FP view) — never suppressed here.
		return false;
	}

	@Override
	public boolean hasItemModel(jsettlers.common.material.EMaterialType material) {
		// Phases 2–4: item stacks always use the original 2D sprites — never suppressed here.
		return false;
	}

	static int treeTypeAt(int x, int y) {
		return (x + x / 5 + y / 3 + y + y / 7) % 7;
	}

	static String treeModelBase(int x, int y, float progress) {
		if (progress >= 0.99f) return "nature_tree_" + treeTypeAt(x, y);
		if (progress >= 0.66f) return "nature_tree_medium";
		return "nature_tree_small";
	}

	@Override
	public boolean hasTreeModel(int x, int y, float progress) {
		// Trees stay original 2D sprites in bird view (GLB tree textures have alpha artifacts).
		return false;
	}

	private final Map<String, LoadedModel> fileCache = new HashMap<>();

	private LoadedModel loadFile(String baseName) throws Exception {
		LoadedModel cached = fileCache.get(baseName);
		if (cached != null) return cached;
		GlbLoader.Model model = GlbLoader.load(modelsDir.resolve(baseName + ".glb"));
		LoadedModel lm = new LoadedModel();
		lm.vao = glGenVertexArrays();
		glBindVertexArray(lm.vao);
		upload(model.positions, 0, 3);
		upload(model.normals != null ? model.normals : new float[model.positions.length], 1, 3);
		upload(model.uvs != null ? model.uvs : new float[model.positions.length / 3 * 2], 2, 2);
		int colVbo = glGenBuffers(); glBindBuffer(GL_ARRAY_BUFFER, colVbo);
		float[] white = new float[model.positions.length / 3 * 4];
		java.util.Arrays.fill(white, 1f);
		FloatBuffer fb = BufferUtils.createFloatBuffer(white.length); fb.put(white); fb.flip();
		glBufferData(GL_ARRAY_BUFFER, fb, GL_STATIC_DRAW);
		glEnableVertexAttribArray(3); glVertexAttribPointer(3, 4, GL_FLOAT, false, 16, 0);
		int ibo = glGenBuffers(); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
		IntBuffer ib = BufferUtils.createIntBuffer(model.indices.length); ib.put(model.indices); ib.flip();
		glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
		lm.indexCount = model.indices.length;
		glBindVertexArray(0);
		if (model.imageBytes != null) {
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
				lm.texture = tex;
			}
		}
		fileCache.put(baseName, lm);
		return lm;
	}

	private void drawLoaded(LoadedModel lm, Matrix4f proj, Matrix4f modelMat) {
		glUniformMatrix4fv(uModel, false, modelMat.get(direct16()));
		glUniformMatrix4fv(uMvp, false, new Matrix4f(proj).mul(modelMat).get(direct16()));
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

	@Override
	public void drawBird3D(GLDrawContext gl, MapDrawContext context, IGraphicsGrid map, int width, int height) {
		if (!(gl instanceof LWJGLDrawContext) || initFailed) {
			return;
		}
		try {
			if (program == -1) compileProgram();
			render(gl, context, map, width, height);
		} catch (Throwable t) {
			initFailed = true;
			System.err.println("[Bird3D] disabled after error: " + t);
			t.printStackTrace();
		} finally {
			((LWJGLDrawContext) gl).resetBindingCaches();
		}
	}

	private void compileProgram() {
		String vert = "#version 330 core\n"
				+ "layout(location=0) in vec3 aPos;\n"
				+ "layout(location=1) in vec3 aNorm;\n"
				+ "layout(location=2) in vec2 aUv;\n"
				+ "layout(location=3) in vec4 aColor;\n"
				+ "uniform mat4 uMvp; uniform mat4 uModel;\n"
				+ "out vec3 vNorm; out vec2 vUv; out vec4 vColor;\n"
				+ "void main(){ vNorm = transpose(inverse(mat3(uModel))) * aNorm; vUv = aUv; vColor = aColor;"
				+ " gl_Position = uMvp * vec4(aPos,1.0); }\n";
		String frag = "#version 330 core\n" + WorldShader.source("daylight.glsl")
				+ "in vec3 vNorm; in vec2 vUv; in vec4 vColor;\n"
				+ "uniform sampler2D uTex; uniform int uUseTex; uniform int uAlphaTest; uniform int uUnlit;\n"
				+ "uniform float uVisibility; uniform int uUseTorso; uniform vec3 uTorsoColor;\n"
				+ "out vec4 oColor;\n"
				+ "void main(){ vec3 base = vColor.rgb; float alpha = 1.0;"
				+ " if(uUseTex==1){ vec4 t = texture(uTex, vUv);"
				+ "  if(uUseTorso==1 && t.a < 0.1 && t.r > 0.5){ base = uTorsoColor * t.b; }"
				+ "  else { if(uAlphaTest==1 && t.a < 0.5) discard; base = t.rgb; if(uUnlit==1 && uAlphaTest==0) alpha = t.a; } }"
				+ " oColor = vec4(uUnlit==1 ? base : daylight(base, vNorm) * uVisibility, alpha); }\n";
		int vs = glCreateShader(GL_VERTEX_SHADER); glShaderSource(vs, vert); glCompileShader(vs);
		int fs = glCreateShader(GL_FRAGMENT_SHADER); glShaderSource(fs, frag); glCompileShader(fs);
		program = glCreateProgram();
		glAttachShader(program, vs); glAttachShader(program, fs); glLinkProgram(program);
		if (glGetProgrami(program, GL_LINK_STATUS) == 0)
			throw new RuntimeException("Bird3D shader link failed: " + glGetProgramInfoLog(program));
		uVisibility = glGetUniformLocation(program, "uVisibility");
		uMvp = glGetUniformLocation(program, "uMvp");
		uModel = glGetUniformLocation(program, "uModel");
		uUseTex = glGetUniformLocation(program, "uUseTex");
		uAlphaTest = glGetUniformLocation(program, "uAlphaTest");
		uUnlit = glGetUniformLocation(program, "uUnlit");
		uUseTorso = glGetUniformLocation(program, "uUseTorso");
		uTorsoColor = glGetUniformLocation(program, "uTorsoColor");
	}

	/** Unit quad: x in [-0.5,0.5], y in [0,1] (anchor bottom-center). UV v=0 at top row of image. */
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

	private Integer spriteTexture(String baseName) {
		Integer cached = spriteTexCache.get(baseName);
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
			spriteTexCache.put(baseName, tex);
			spriteDimCache.put(baseName, new int[]{w, h});
			return tex;
		} catch (Exception e) {
			return null;
		}
	}

	private void drawSprite(String baseName, Matrix4f proj, Matrix4f modelMat) {
		Integer tex = spriteTexture(baseName);
		if (tex == null) return;
		glUniformMatrix4fv(uModel, false, modelMat.get(direct16()));
		glUniformMatrix4fv(uMvp, false, new Matrix4f(proj).mul(modelMat).get(direct16()));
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

	private void ensureMayorLabel() {
		if (mayorLabelTex != -1) return;
		BufferedImage img = ChatPanel.nameplate("Bürgermeister");
		mayorLabelW = img.getWidth();
		mayorLabelH = img.getHeight();
		ByteBuffer px = BufferUtils.createByteBuffer(mayorLabelW * mayorLabelH * 4);
		for (int y = 0; y < mayorLabelH; y++) {
			for (int x = 0; x < mayorLabelW; x++) {
				int argb = img.getRGB(x, y);
				px.put((byte) ((argb >> 16) & 0xFF));
				px.put((byte) ((argb >> 8) & 0xFF));
				px.put((byte) (argb & 0xFF));
				px.put((byte) ((argb >> 24) & 0xFF));
			}
		}
		px.flip();
		mayorLabelTex = glGenTextures();
		glBindTexture(GL_TEXTURE_2D, mayorLabelTex);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
		glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
		glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, mayorLabelW, mayorLabelH, 0, GL_RGBA, GL_UNSIGNED_BYTE, px);
	}

	private void drawMayorLabel(Matrix4f proj, Matrix4f modelMat) {
		ensureMayorLabel();
		glEnable(GL_BLEND);
		glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
		glUniformMatrix4fv(uModel, false, modelMat.get(direct16()));
		glUniformMatrix4fv(uMvp, false, new Matrix4f(proj).mul(modelMat).get(direct16()));
		glUniform1i(uAlphaTest, 0);
		glUniform1i(uUnlit, 1);
		glUniform1i(uUseTorso, 0);
		glBindVertexArray(quadVao());
		glActiveTexture(GL_TEXTURE0);
		glBindTexture(GL_TEXTURE_2D, mayorLabelTex);
		glUniform1i(uUseTex, 1);
		glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0);
		glUniform1i(uUnlit, 0);
		glDisable(GL_BLEND);
	}

	private void drawLiveSettler(LiveSettlerTextureCache.Entry entry, jsettlers.common.Color playerColor, Matrix4f proj, Matrix4f modelMat) {
		if (entry == null) return;
		glUniformMatrix4fv(uModel, false, modelMat.get(direct16()));
		glUniformMatrix4fv(uMvp, false, new Matrix4f(proj).mul(modelMat).get(direct16()));
		glUniform1i(uAlphaTest, 1);
		glUniform1i(uUnlit, 1);
		glUniform1i(uUseTorso, 1);
		glUniform3f(uTorsoColor, playerColor.getRed(), playerColor.getGreen(), playerColor.getBlue());
		glBindVertexArray(quadVao());
		glActiveTexture(GL_TEXTURE0);
		glBindTexture(GL_TEXTURE_2D, entry.texture);
		glUniform1i(uUseTex, 1);
		glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0);
		glUniform1i(uUseTorso, 0);
		glUniform1i(uAlphaTest, 0);
		glUniform1i(uUnlit, 0);
	}

	private void drawBirdOccupiers(Matrix4f buildingProj, float pitch, IBuilding.IOccupied building, BuildingOccupiers occupiers) {
		try {
			for (IBuildingOccupier occupier : building.getOccupiers()) {
				OccupierPlace place = occupier.getPlace();
				BuildingOccupiers.Slot slot = occupiers.slot(place);
				IGraphicsMovable movable = occupier.getMovable();
				if (slot == null || movable == null || movable.getPlayer() == null) continue;
				ECivilisation civ = movable.getPlayer().getCivilisation();
				Image image = place.getSoldierClass() == ESoldierClass.INFANTRY
						? SettlerImageMap.getInstance().getImageForSettler(civ, movable.getMovableType(),
								jsettlers.common.movable.EMovableAction.NO_ACTION,
								jsettlers.common.material.EMaterialType.NO_MATERIAL,
								place.looksRight() ? jsettlers.common.movable.EDirection.SOUTH_EAST
										: jsettlers.common.movable.EDirection.SOUTH_WEST, 0f)
						: SettlerImageMap.getInstance().getImageForSettler(movable, movable.getMoveProgress(), null);
				LiveSettlerTextureCache.Entry entry = liveSettlers.get(image);
				if (entry == null) continue;
				float w = entry.width / WorldGrid.PIXELS;
				float h = entry.height / WorldGrid.PIXELS;
				float anchorShiftX = place.getSoldierClass() == ESoldierClass.INFANTRY
						? (entry.left + entry.width * 0.5f) / WorldGrid.PIXELS : 0f;
				Matrix4f quad = new Matrix4f().translate(slot.x + anchorShiftX, slot.y, slot.z).rotateX(-pitch).scale(w, h, 1);
				drawLiveSettler(entry, MapDrawContext.getPlayerColor(movable.getPlayer().getPlayerId()), buildingProj, quad);
			}
		} catch (java.util.ConcurrentModificationException ignored) {
		}
	}

	private float spriteAspect(String baseName, float fallback) {
		int[] d = spriteDimCache.get(baseName);
		if (d == null) { spriteTexture(baseName); d = spriteDimCache.get(baseName); }
		return d != null && d[1] > 0 ? (float) d[0] / d[1] : fallback;
	}

	private LoadedModel load(IBuilding building) throws Exception {
		EBuildingType type = building.getBuildingVariant().getType();
		LoadedModel cached = cache.get(type);
		if (cached != null) return cached;
		GlbLoader.Model model = GlbLoader.load(modelPath(type));
		LoadedModel lm = new LoadedModel();
		lm.vao = glGenVertexArrays();
		glBindVertexArray(lm.vao);
		upload(model.positions, 0, 3);
		upload(model.normals != null ? model.normals : new float[model.positions.length], 1, 3);
		upload(model.uvs != null ? model.uvs : new float[model.positions.length / 3 * 2], 2, 2);
		int colVbo = glGenBuffers(); glBindBuffer(GL_ARRAY_BUFFER, colVbo);
		float[] white = new float[model.positions.length / 3 * 4];
		java.util.Arrays.fill(white, 1f);
		FloatBuffer fb = BufferUtils.createFloatBuffer(white.length); fb.put(white); fb.flip();
		glBufferData(GL_ARRAY_BUFFER, fb, GL_STATIC_DRAW);
		glEnableVertexAttribArray(3); glVertexAttribPointer(3, 4, GL_FLOAT, false, 16, 0);
		int ibo = glGenBuffers(); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
		IntBuffer ib = BufferUtils.createIntBuffer(model.indices.length); ib.put(model.indices); ib.flip();
		glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
		lm.indexCount = model.indices.length;
		glBindVertexArray(0);
		if (model.imageBytes != null) {
			BufferedImage img = ImageIO.read(new ByteArrayInputStream(model.imageBytes));
			if (img != null) {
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
				lm.texture = tex;
			}
		}
		lm.placement = BuildingPlacement.fit(model, building);
		lm.occupiers = BuildingOccupiers.fit(model, lm.placement, building.getBuildingVariant());
		cache.put(type, lm);
		if (!loggedOnce) {
			loggedOnce = true;
			System.err.println("[Bird3D] first model loaded: " + type + " tris=" + lm.indexCount / 3 + " dir=" + modelsDir);
		}
		return lm;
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

	private static FloatBuffer direct16() {
		return BufferUtils.createFloatBuffer(16);
	}

	private static final class Placed {
		final IBuilding building; final int x, y;
		Placed(IBuilding building, int x, int y) { this.building = building; this.x = x; this.y = y; }
	}

	private static final class DeferredDraw {
		final float sortKey;
		final Runnable draw;
		DeferredDraw(float sortKey, Runnable draw) { this.sortKey = sortKey; this.draw = draw; }
	}

	private void render(GLDrawContext gl, MapDrawContext context, IGraphicsGrid map, int width, int height) throws Exception {
		FloatRectangle screenRect = context.getScreen().getPosition().bigger(400f);
		jsettlers.common.map.shapes.MapRectangle rect = context.getConverter().getMapForScreen(screenRect);
		int minX = Math.max(0, rect.getMinX()), minY = Math.max(0, rect.getMinY());
		int maxX = Math.min(map.getWidth() - 1, rect.getMinX() + rect.getWidth() + rect.getHeight() / 2);
		int maxY = Math.min(map.getHeight() - 1, rect.getMinY() + rect.getHeight());

		// Mayor avatar spawns at the screen centre the first time the bird view runs.
		// (Tile at the centre pixel via the converter inverse — the MapRectangle centre is NOT
		// the screen centre because isometric lines shift by line/2.)
		if (!FirstPersonRendererProvider.hasMayor()) {
			jsettlers.common.position.ShortPoint2D c = context.getPositionOnScreen(width / 2f, height / 2f);
			MayorGround.spawn(map, c.x, c.y);
		}

		List<Placed> placed = new ArrayList<>();
		List<jsettlers.common.movable.IGraphicsMovable> figures = new ArrayList<>();
		List<Object[]> stacks = new ArrayList<>(); // [material, x, y, size]
		List<Object[]> trees = new ArrayList<>(); // [baseName, x, y]
		for (int y = minY; y <= maxY; y++) {
			int line = y - rect.getMinY();
			for (int x = Math.max(minX, rect.getLineStartX(line)); x <= Math.min(maxX, rect.getLineEndX(line)); x++) {
				IMapObject o = map.getVisibleMapObjectsAt(x, y);
				while (o != null) {
					if (o.getObjectType() == EMapObjectType.BUILDING && o instanceof IBuilding) {
						IBuilding b = (IBuilding) o;
						if (b.getStateProgress() >= 0.99f && hasModel(b.getBuildingVariant().getCivilisation(), b.getBuildingVariant().getType())) {
							placed.add(new Placed(b, x, y));
						}
					} else if (o.getObjectType() == EMapObjectType.TREE_ADULT) {
						if (hasTreeModel(x, y, 1f)) trees.add(new Object[]{treeModelBase(x, y, 1f), x, y});
					} else if (o.getObjectType() == EMapObjectType.TREE_GROWING) {
						float pr = o.getStateProgress();
						if (hasTreeModel(x, y, pr)) trees.add(new Object[]{treeModelBase(x, y, pr), x, y});
					} else if (o.getObjectType() == EMapObjectType.STACK_OBJECT && o instanceof jsettlers.common.mapobject.IStackMapObject) {
						jsettlers.common.mapobject.IStackMapObject st = (jsettlers.common.mapobject.IStackMapObject) o;
						if (st.getSize() > 0 && hasItemModel(st.getMaterialType())) {
							stacks.add(new Object[]{st.getMaterialType(), x, y, (int) st.getSize()});
						}
					}
					o = o.getNextObject();
				}
				jsettlers.common.movable.IGraphicsMovable mv = map.getMovableAt(x, y);
				if (mv != null && hasFigureModel(mv)) figures.add(mv);
			}
		}
		if (placed.isEmpty() && figures.isEmpty() && stacks.isEmpty() && trees.isEmpty() && !FirstPersonRendererProvider.hasMayor()) return;
		placed.sort(Comparator.comparingInt(p -> p.y));

		float yaw = (float) Math.toRadians(Double.parseDouble(System.getProperty("jsettlers.bird3d.yawDeg", "35")));
		float pitch = (float) Math.toRadians(Double.parseDouble(System.getProperty("jsettlers.bird3d.pitchDeg", Double.toString(Math.toDegrees(WorldGrid.PITCH)))));
		float scaleMul = Float.parseFloat(System.getProperty("jsettlers.bird3d.scaleMul", "1.0"));
		float dxTiles = Float.parseFloat(System.getProperty("jsettlers.bird3d.dxTiles", "0"));
		float dyTiles = Float.parseFloat(System.getProperty("jsettlers.bird3d.dyTiles", "0"));

		float zoom = context.getScreen().getZoom();
		float left = context.getScreen().getLeft();
		float bottom = context.getScreen().getBottom();
		float flipY = "true".equalsIgnoreCase(System.getProperty("jsettlers.bird3d.flipY", "false")) ? -1f : 1f;

		glViewport(0, 0, width, height);
		if (FirstPersonRendererProvider.isUpscaledEnabled()) glClear(GL_DEPTH_BUFFER_BIT);
		glEnable(GL_DEPTH_TEST);
		glUseProgram(program);
		Matrix4f proj = new Matrix4f().ortho(0, width, 0, height, -1000f, 1000f);
		boolean upscaledMode = FirstPersonRendererProvider.getGraphicsMode() == GraphicsMode.UPSCALED;
		// In upscaled mode buildings+figures are drawn painter-sorted by (x+y) so figures behind
		// buildings are occluded by them and figures in front walk in front (no walking through walls).
		java.util.List<DeferredDraw> deferredSprites = new ArrayList<>();
		for (Placed p : placed) {
			EBuildingType type = p.building.getBuildingVariant().getType();
			float[] fp = footprints().get(type.name().toLowerCase(Locale.ROOT));
			float ox = fp != null ? (fp[0] + fp[1]) / 2f : 0f;
			float oy = fp != null ? (fp[2] + fp[3]) / 2f : 0f;
			float typeScale = fp != null ? (fp[1] - fp[0] + 1) / 2f : 1f;
			if (upscaledMode) {
				// Upscaled mode: building as upright screen-space sprite anchored like the original
				// (GFX offset fractions at the building origin tile), deferred for painter sorting.
				String base = "roman_building_" + type.name().toLowerCase(Locale.ROOT);
				if (origBuildingSizes == null) origBuildingSizes = origSizes("building_sizes.tsv", null);
				int[] bsz = origBuildingSizes.get(base);
				float bw = (bsz != null ? bsz[0] : 90f) * zoom
						* Float.parseFloat(System.getProperty("jsettlers.bird3d.buildingSpriteScale", "1.0"));
				float bh = bw / spriteAspect(base, 1.1f);
				float[] anch = origBuildingAnchor(base);
				float th0 = map.getVisibleHeightAt(p.x, p.y);
				// Anchor at the building origin tile like the game draw() (converter centers int tiles)
				float adx = context.getConverter().getViewX(p.x + dxTiles, p.y + dyTiles, th0);
				float ady = context.getConverter().getViewY(p.x + dxTiles, p.y + dyTiles, th0);
				float apx = (adx - left) * zoom;
				float apy = flipY * (ady - bottom) * zoom;
				Matrix4f spriteMat = new Matrix4f().translate(apx - anch[0] * bw, apy - (1f - anch[1]) * bh, 0).scale(bw, bh, 1);
				deferredSprites.add(new DeferredDraw((p.x + ox) + (p.y + oy), () -> drawSprite(base, proj, spriteMat)));
				continue;
			}
			LoadedModel lm = load(p.building);
			glUniform1f(uVisibility, map.getVisibleStatus(p.x, p.y) / (float) jsettlers.common.CommonConstants.FOG_OF_WAR_VISIBLE);
			float ground = map.getVisibleHeightAt(p.x, p.y);
			float sx = (context.getConverter().getViewX(p.x + dxTiles, p.y + dyTiles, ground) + context.getOffsetX()) * zoom;
			float sy = (context.getConverter().getViewY(p.x + dxTiles, p.y + dyTiles, ground) + context.getOffsetY()) * zoom * flipY;
			Matrix4f modelMat = new Matrix4f();
			if (lm.placement != null) {
				lm.placement.apply(modelMat, yaw);
			} else {
				modelMat.translate(WorldGrid.x(ox, oy), 0, WorldGrid.z(oy)).rotateY(yaw).scale(typeScale);
			}
			float pixels = WorldGrid.PIXELS * zoom * scaleMul;
			float rowDepth = MapObjectDrawer.depthPerRow(map.getHeight());
			// Match the sprite projection's [-1,1] depth range while preserving depth within each mesh.
			Matrix4f buildingProj = new Matrix4f().ortho(0, width, 0, height, -1, 1)
					.translate(sx, sy, p.y * rowDepth).scale(pixels, pixels, rowDepth * 0.55f)
					.rotateX(pitch);
			Matrix4f mvp = new Matrix4f(buildingProj).mul(modelMat);
			glUniformMatrix4fv(uModel, false, modelMat.get(direct16()));
			glUniformMatrix4fv(uMvp, false, mvp.get(direct16()));
			glBindVertexArray(lm.vao);
			if (lm.texture != -1) {
				glActiveTexture(GL_TEXTURE0);
				glBindTexture(GL_TEXTURE_2D, lm.texture);
				glUniform1i(uUseTex, 1);
			} else {
				glUniform1i(uUseTex, 0);
			}
			glDrawElements(GL_TRIANGLES, lm.indexCount, GL_UNSIGNED_INT, 0);
			if (p.building instanceof IBuilding.IOccupied && lm.occupiers != null
					&& map.getVisibleStatus(p.x, p.y) > CommonConstants.FOG_OF_WAR_EXPLORED) {
				drawBirdOccupiers(buildingProj, pitch, (IBuilding.IOccupied) p.building, lm.occupiers);
			}
		}

		// Trees at their tile positions
		float treeScaleMul = Float.parseFloat(System.getProperty("jsettlers.bird3d.treeScaleMul", "3.0"));
		trees.sort(Comparator.comparingInt(t -> (Integer) t[1] + (Integer) t[2]));
		for (Object[] tr : trees) {
			String base = (String) tr[0];
			int tx2 = (Integer) tr[1], ty2 = (Integer) tr[2];
			float tileH = map.getVisibleHeightAt(tx2, ty2);
			float drawX = context.getConverter().getViewX(tx2 + 0.5f, ty2 + 0.5f, tileH);
			float drawY = context.getConverter().getViewY(tx2 + 0.5f, ty2 + 0.5f, tileH);
			float px = (drawX - left) * zoom;
			float py = flipY * (drawY - bottom) * zoom;
			float s = DrawConstants.DISTANCE_X * zoom * treeScaleMul;
			Matrix4f modelMat = new Matrix4f()
					.translate(px, py, 0)
					.rotateX(pitch)
					.rotateY(yaw)
					.scale(s);
			drawLoaded(loadFile(base), proj, modelMat);
		}

		// Figures (settlers/animals) as upright 3D sprites at interpolated walking positions.
		// Sprite frame = the movable's own direction (all 6 directions exist in the game data).
		float figHeightProp = Float.parseFloat(System.getProperty("jsettlers.bird3d.figureSpriteHeight", "0"));
		float figScale = Float.parseFloat(System.getProperty("jsettlers.bird3d.figureSpriteScale", "1.0"));
		figures.sort(Comparator.comparingDouble(mv2 -> mv2.getPosition().x + mv2.getPosition().y));
		for (jsettlers.common.movable.IGraphicsMovable mv : figures) {
			jsettlers.common.position.ShortPoint2D pos = mv.getPosition();
			float ex = pos.x, ey = pos.y;
			float eh = map.getVisibleHeightAt(pos.x, pos.y);
			if (mv.getAction() == jsettlers.common.movable.EMovableAction.WALKING) {
				jsettlers.common.movable.EDirection inv = mv.getDirection().getInverseDirection();
				float f = 1f - mv.getMoveProgress();
				ex += inv.gridDeltaX * f;
				ey += inv.gridDeltaY * f;
				int tx2 = Math.max(0, Math.min(map.getWidth() - 1, Math.round(ex)));
				int ty2 = Math.max(0, Math.min(map.getHeight() - 1, Math.round(ey)));
				eh = eh + f * (map.getVisibleHeightAt(tx2, ty2) - eh);
			}
			float drawX = context.getConverter().getViewX(ex, ey, eh);
			float drawY = context.getConverter().getViewY(ex, ey, eh);
			float px = (drawX - left) * zoom;
			float py = flipY * (drawY - bottom) * zoom;
			jsettlers.graphics.image.Image settlerImg = jsettlers.graphics.map.draw.settlerimages.SettlerImageMap.getInstance()
					.getImageForSettler(mv, mv.getMoveProgress(), null);
			LiveSettlerTextureCache.Entry entry = liveSettlers.get(settlerImg);
			if (entry == null) continue;
			float h = (figHeightProp > 0 ? figHeightProp : entry.height * figScale) * zoom;
			float w = h * ((float) entry.width / entry.height);
			Matrix4f modelMat = new Matrix4f()
					.translate(px, py, 0)
					.scale(w, h, 1);
			jsettlers.common.Color pColor = MapDrawContext.getPlayerColor(mv.getPlayer() != null ? mv.getPlayer().getPlayerId() : (byte) 0);
			if (upscaledMode) {
				deferredSprites.add(new DeferredDraw(ex + ey, () -> drawLiveSettler(entry, pColor, proj, modelMat)));
			} else {
				drawLiveSettler(entry, pColor, proj, modelMat);
			}
		}

		// Mayor avatar (pioneer) at his position; the targeted state gets a gold marker overhead.
		if (FirstPersonRendererProvider.hasMayor()) {
			float mx = FirstPersonRendererProvider.getMayorX() - 0.5f;
			float my = FirstPersonRendererProvider.getMayorY() - 0.5f;
			float mh = map.getVisibleHeightAt(Math.max(0, Math.min(map.getWidth() - 1, Math.round(mx))), Math.max(0, Math.min(map.getHeight() - 1, Math.round(my))));
			float mdx = context.getConverter().getViewX(mx, my, mh);
			float mdy = context.getConverter().getViewY(mx, my, mh);
			float mpx = (mdx - left) * zoom;
			float mpy = flipY * (mdy - bottom) * zoom;

			jsettlers.graphics.image.Image mayorImg = jsettlers.graphics.map.draw.settlerimages.SettlerImageMap.getInstance()
					.getImageForSettler(FirstPersonRendererProvider.getMayorCivilisation(),
							jsettlers.common.movable.EMovableType.PIONEER,
							jsettlers.common.movable.EMovableAction.NO_ACTION,
							jsettlers.common.material.EMaterialType.NO_MATERIAL,
							jsettlers.common.movable.EDirection.SOUTH_EAST, 0f);
			LiveSettlerTextureCache.Entry mayorEntry = liveSettlers.get(mayorImg);
			if (mayorEntry != null) {
				// 1.4x scale + permanent gold marker: the mayor must be findable at a glance among the settlers.
				float mheight = mayorEntry.height * zoom * Float.parseFloat(System.getProperty("jsettlers.mayor.scale", "1.4"));
				float mwidth = mheight * ((float) mayorEntry.width / mayorEntry.height);
				Matrix4f mm = new Matrix4f().translate(mpx, mpy, 0).scale(mwidth, mheight, 1);
				jsettlers.common.Color mayorColor = MapDrawContext.getPlayerColor(FirstPersonRendererProvider.getMayorPlayerId());
				if (upscaledMode) {
					deferredSprites.add(new DeferredDraw(mx + my, () -> drawLiveSettler(mayorEntry, mayorColor, proj, mm)));
				} else {
					// No depth test: the mayor must stay visible/clickable even when standing behind a GLB building.
					glDisable(GL_DEPTH_TEST);
					drawLiveSettler(mayorEntry, mayorColor, proj, mm);
					glEnable(GL_DEPTH_TEST);
				}
				ensureMayorLabel();
				float lh = Math.max(16f, Math.min(24f, 18f * zoom));
				float lw = lh * ((float) mayorLabelW / mayorLabelH);
				Matrix4f lm = new Matrix4f().translate(mpx, mpy + mheight * 1.06f, 0).scale(lw, lh, 1);
				if (upscaledMode) {
					deferredSprites.add(new DeferredDraw((mx + my) + 0.002f, () -> drawMayorLabel(proj, lm)));
				} else {
					glDisable(GL_DEPTH_TEST);
					drawMayorLabel(proj, lm);
					glEnable(GL_DEPTH_TEST);
				}
			}
		}

		// Item stacks: weapons/tools lie flat as 3D sprites; iron and coal sacks stay GLB objects.
		float itemScaleMul = Float.parseFloat(System.getProperty("jsettlers.bird3d.itemScaleMul", "2.2"));
		float itemSpriteWProp = Float.parseFloat(System.getProperty("jsettlers.bird3d.itemSpriteWidth", "0"));
		float itemSpriteScale = Float.parseFloat(System.getProperty("jsettlers.bird3d.itemSpriteScale", "1.0"));
		if (origItemSizes == null) origItemSizes = origSizes("item_sizes.tsv", null);
		for (Object[] st : stacks) {
			jsettlers.common.material.EMaterialType mat = (jsettlers.common.material.EMaterialType) st[0];
			int sx = (Integer) st[1], sy = (Integer) st[2];
			float tileH = map.getVisibleHeightAt(sx, sy);
			float drawX = context.getConverter().getViewX(sx + 0.5f, sy + 0.5f, tileH);
			float drawY = context.getConverter().getViewY(sx + 0.5f, sy + 0.5f, tileH);
			float px = (drawX - left) * zoom;
			float py = flipY * (drawY - bottom) * zoom;
			int stackCount = Math.min((Integer) st[3], 12);
			// Pile sprite (original game uses one baked pile image per count): prefer it over copies.
			String pileBase0 = "roman_item_" + mat.name().toLowerCase(Locale.ROOT);
			String pileFound = null;
			if (!(isGlbItem(mat) && FirstPersonRendererProvider.getGraphicsMode() == GraphicsMode.GLB)) {
				for (int c = stackCount; c >= 2; c--) {
					if (spriteExists(pileBase0 + "_c" + c)) { pileFound = pileBase0 + "_c" + c; break; }
				}
			}
			if (pileFound != null) {
				if (origPileSizes == null) origPileSizes = origSizes("pile_sizes.tsv", null);
				int[] psz = origPileSizes.get(pileFound);
				float pw = (psz != null ? psz[0] : 24f) * zoom * itemSpriteScale;
				float ph = (psz != null ? psz[1] : 24f) * zoom * itemSpriteScale;
				// pile anchor: bottom-center at tile center like original stack sprite
				Matrix4f pileMat = new Matrix4f().translate(px - pw / 2, py, 0).scale(pw, ph, 1);
				pileMat = new Matrix4f().translate(px, py, 0).scale(pw, ph, 1);
				// quad origin is bottom-center in our sprite geometry (x -0.5..0.5): translate by center is correct
				drawSprite(pileFound, proj, pileMat);
				continue;
			}
			for (int ci = 0; ci < stackCount; ci++) {
				float gx = ((ci % 4) - 1.5f) * 0.18f;
				float gy = ((ci / 4) - 0.5f) * 0.18f;
				float cdx = context.getConverter().getViewX(sx + 0.5f + gx, sy + 0.5f + gy, tileH);
				float cdy = context.getConverter().getViewY(sx + 0.5f + gx, sy + 0.5f + gy, tileH);
				float cpx = (cdx - left) * zoom;
				float cpy = flipY * (cdy - bottom) * zoom;
			if (isGlbItem(mat) && FirstPersonRendererProvider.getGraphicsMode() == GraphicsMode.GLB) {
				float s = DrawConstants.DISTANCE_X * zoom * itemScaleMul;
				Matrix4f modelMat = new Matrix4f()
						.translate(cpx, cpy, 0)
						.rotateX(pitch)
						.rotateY(yaw)
						.scale(s);
				drawLoaded(loadFile("roman_item_" + mat.name().toLowerCase(Locale.ROOT)), proj, modelMat);
			} else {
				// Upright screen-space sprite at original size (flat ground quads looked tiny/flat).
				String base = "roman_item_" + mat.name().toLowerCase(Locale.ROOT);
				int[] isz = origItemSizes.get(base);
				float w = (itemSpriteWProp > 0 ? itemSpriteWProp : (isz != null ? isz[0] : 20f) * itemSpriteScale) * zoom;
				float h = (isz != null ? isz[1] : 20f) * zoom * itemSpriteScale;
				if (itemSpriteWProp > 0) h = w / spriteAspect(base, 1.4f);
				Matrix4f modelMat = new Matrix4f()
						.translate(cpx, cpy, 0)
						.scale(w * 0.85f, h * 0.85f, 1);
				drawSprite(base, proj, modelMat);
			}
			}
		}
		if (upscaledMode && !deferredSprites.isEmpty()) {
			// Painter-sort buildings+figures by (x+y): depth test off, later entries draw on top.
			deferredSprites.sort(Comparator.comparingDouble(e -> e.sortKey));
			glDisable(GL_DEPTH_TEST);
			for (DeferredDraw e : deferredSprites) {
				e.draw.run();
			}
			glEnable(GL_DEPTH_TEST);
		}
		glBindVertexArray(0);
		glUseProgram(0);
		GL11.glFinish();
	}
}
