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
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.mapobject.EMapObjectType;
import jsettlers.common.mapobject.IMapObject;
import jsettlers.common.player.ECivilisation;
import jsettlers.common.position.FloatRectangle;
import jsettlers.graphics.map.MapDrawContext;
import jsettlers.graphics.map.draw.DrawConstants;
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
	private int program = -1, uMvp = -1, uModel = -1, uUseTex = -1;
	private boolean initFailed = false;
	private boolean loggedOnce = false;

	private static final class LoadedModel {
		int vao, indexCount, texture = -1;
	}

	public LwjglBird3DRenderer(Path modelsDir) {
		this.modelsDir = modelsDir;
	}

	private Path modelPath(EBuildingType type) {
		return modelsDir.resolve("roman_building_" + type.name().toLowerCase(Locale.ROOT) + ".glb");
	}

	@Override
	public boolean hasModel(ECivilisation civilisation, EBuildingType type) {
		return civilisation == ECivilisation.ROMAN && Files.exists(modelPath(type));
	}

	private Path figurePath(jsettlers.common.movable.IGraphicsMovable movable) {
		return modelsDir.resolve("roman_figure_" + movable.getMovableType().name().toLowerCase(Locale.ROOT) + ".glb");
	}

	private Path itemPath(jsettlers.common.material.EMaterialType material) {
		return modelsDir.resolve("roman_item_" + material.name().toLowerCase(Locale.ROOT) + ".glb");
	}

	@Override
	public boolean hasFigureModel(jsettlers.common.movable.IGraphicsMovable movable) {
		try {
			if (movable == null || movable.getMovableType() == null || movable.getMovableType().isShip()) return false;
			if (movable.getPlayer() == null || movable.getPlayer().getCivilisation() != ECivilisation.ROMAN) return false;
			return Files.exists(figurePath(movable));
		} catch (Throwable t) {
			return false;
		}
	}

	@Override
	public boolean hasItemModel(jsettlers.common.material.EMaterialType material) {
		return material != null && material.getStackIndex() > 0 && Files.exists(itemPath(material));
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
		return progress >= 0.33f && Files.exists(modelsDir.resolve(treeModelBase(x, y, progress) + ".glb"));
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
				+ "void main(){ vNorm = normalize(mat3(uModel) * aNorm); vUv = aUv; vColor = aColor;"
				+ " gl_Position = uMvp * vec4(aPos,1.0); }\n";
		String frag = "#version 330 core\n"
				+ "in vec3 vNorm; in vec2 vUv; in vec4 vColor;\n"
				+ "uniform sampler2D uTex; uniform int uUseTex;\n"
				+ "out vec4 oColor;\n"
				+ "void main(){ vec3 base = vColor.rgb;"
				+ " if(uUseTex==1) base = texture(uTex, vUv).rgb;"
				+ " vec3 lightDir = normalize(vec3(0.45,0.8,0.35));"
				+ " float diff = length(vNorm) > 0.5 ? max(dot(normalize(vNorm), lightDir), 0.0) : 0.75;"
				+ " float lit = 0.55 + 0.45*diff; oColor = vec4(base*lit, 1.0); }\n";
		int vs = glCreateShader(GL_VERTEX_SHADER); glShaderSource(vs, vert); glCompileShader(vs);
		int fs = glCreateShader(GL_FRAGMENT_SHADER); glShaderSource(fs, frag); glCompileShader(fs);
		program = glCreateProgram();
		glAttachShader(program, vs); glAttachShader(program, fs); glLinkProgram(program);
		if (glGetProgrami(program, GL_LINK_STATUS) == 0)
			throw new RuntimeException("Bird3D shader link failed: " + glGetProgramInfoLog(program));
		uMvp = glGetUniformLocation(program, "uMvp");
		uModel = glGetUniformLocation(program, "uModel");
		uUseTex = glGetUniformLocation(program, "uUseTex");
	}

	private LoadedModel load(EBuildingType type) throws Exception {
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

	private void render(GLDrawContext gl, MapDrawContext context, IGraphicsGrid map, int width, int height) throws Exception {
		FloatRectangle screenRect = context.getScreen().getPosition().bigger(400f);
		jsettlers.common.map.shapes.MapRectangle rect = context.getConverter().getMapForScreen(screenRect);
		int minX = Math.max(0, rect.getMinX()), minY = Math.max(0, rect.getMinY());
		int maxX = Math.min(map.getWidth() - 1, rect.getMinX() + rect.getWidth());
		int maxY = Math.min(map.getHeight() - 1, rect.getMinY() + rect.getHeight());

		List<Placed> placed = new ArrayList<>();
		List<jsettlers.common.movable.IGraphicsMovable> figures = new ArrayList<>();
		List<Object[]> stacks = new ArrayList<>(); // [material, x, y, size]
		List<Object[]> trees = new ArrayList<>(); // [baseName, x, y]
		for (int y = minY; y <= maxY; y++) {
			for (int x = minX; x <= maxX; x++) {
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
		if (placed.isEmpty() && figures.isEmpty() && stacks.isEmpty() && trees.isEmpty()) return;
		placed.sort(Comparator.comparingInt(p -> p.x + p.y));

		float yaw = (float) Math.toRadians(Double.parseDouble(System.getProperty("jsettlers.bird3d.yawDeg", "35")));
		float pitch = (float) Math.toRadians(Double.parseDouble(System.getProperty("jsettlers.bird3d.pitchDeg", "20")));
		float scaleMul = Float.parseFloat(System.getProperty("jsettlers.bird3d.scaleMul", "1.05"));
		float dxTiles = Float.parseFloat(System.getProperty("jsettlers.bird3d.dxTiles", "0"));
		float dyTiles = Float.parseFloat(System.getProperty("jsettlers.bird3d.dyTiles", "0"));

		float zoom = context.getScreen().getZoom();
		float left = context.getScreen().getLeft();
		float bottom = context.getScreen().getBottom();
		float flipY = "true".equalsIgnoreCase(System.getProperty("jsettlers.bird3d.flipY", "false")) ? -1f : 1f;

		glViewport(0, 0, width, height);
		glClear(GL_DEPTH_BUFFER_BIT);
		glEnable(GL_DEPTH_TEST);
		glUseProgram(program);
		Matrix4f proj = new Matrix4f().ortho(0, width, 0, height, -1000f, 1000f);
		for (Placed p : placed) {
			EBuildingType type = p.building.getBuildingVariant().getType();
			LoadedModel lm = load(type);
			float[] fp = footprints().get(type.name().toLowerCase(Locale.ROOT));
			float ox = fp != null ? (fp[0] + fp[1]) / 2f : 0f;
			float oy = fp != null ? (fp[2] + fp[3]) / 2f : 0f;
			float typeScale = fp != null ? (fp[1] - fp[0] + 1) / 2f : 1f;
			float tileH = map.getVisibleHeightAt(Math.round(p.x + ox), Math.round(p.y + oy));
			float drawX = context.getConverter().getViewX(p.x + ox + dxTiles, p.y + oy + dyTiles, tileH);
			float drawY = context.getConverter().getViewY(p.x + ox + dxTiles, p.y + oy + dyTiles, tileH);
			float px = (drawX - left) * zoom;
			float py = flipY * (drawY - bottom) * zoom;
			float s = DrawConstants.DISTANCE_X * zoom * scaleMul * typeScale;
			Matrix4f modelMat = new Matrix4f()
					.translate(px, py, 0)
					.rotateX(pitch)
					.rotateY(yaw)
					.scale(s);
			Matrix4f mvp = new Matrix4f(proj).mul(modelMat);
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

		// Figures (settlers/animals) at their interpolated walking positions
		float figScaleMul = Float.parseFloat(System.getProperty("jsettlers.bird3d.figureScaleMul", "3.2"));
		float figYaw = Float.parseFloat(System.getProperty("jsettlers.bird3d.figureYawDeg", "215"));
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
			float s = DrawConstants.DISTANCE_X * zoom * figScaleMul;
			Matrix4f modelMat = new Matrix4f()
					.translate(px, py, 0)
					.rotateX(pitch)
					.rotateY((float) Math.toRadians(figYaw))
					.scale(s);
			drawLoaded(loadFile("roman_figure_" + mv.getMovableType().name().toLowerCase(Locale.ROOT)), proj, modelMat);
		}

		// Item stacks
		float itemScaleMul = Float.parseFloat(System.getProperty("jsettlers.bird3d.itemScaleMul", "2.2"));
		for (Object[] st : stacks) {
			jsettlers.common.material.EMaterialType mat = (jsettlers.common.material.EMaterialType) st[0];
			int sx = (Integer) st[1], sy = (Integer) st[2];
			float tileH = map.getVisibleHeightAt(sx, sy);
			float drawX = context.getConverter().getViewX(sx + 0.5f, sy + 0.5f, tileH);
			float drawY = context.getConverter().getViewY(sx + 0.5f, sy + 0.5f, tileH);
			float px = (drawX - left) * zoom;
			float py = flipY * (drawY - bottom) * zoom;
			float s = DrawConstants.DISTANCE_X * zoom * itemScaleMul;
			Matrix4f modelMat = new Matrix4f()
					.translate(px, py, 0)
					.rotateX(pitch)
					.rotateY(yaw)
					.scale(s);
			drawLoaded(loadFile("roman_item_" + mat.name().toLowerCase(Locale.ROOT)), proj, modelMat);
		}
		glBindVertexArray(0);
		glUseProgram(0);
		GL11.glFinish();
	}
}
