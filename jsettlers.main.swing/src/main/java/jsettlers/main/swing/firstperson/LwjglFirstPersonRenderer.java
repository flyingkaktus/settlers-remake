package jsettlers.main.swing.firstperson;

import jsettlers.common.action.CarryMaterialAction;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;
import static org.lwjgl.opengl.GL33.*;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.imageio.ImageIO;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;

import go.graphics.BackgroundDrawHandle;
import go.graphics.GLDrawContext;
import go.graphics.swing.opengl.LWJGLDrawContext;

import jsettlers.common.Color;
import jsettlers.common.CommonConstants;
import jsettlers.common.buildings.EBuildingType;
import jsettlers.common.buildings.IBuilding;
import jsettlers.common.buildings.IBuildingOccupier;
import jsettlers.common.buildings.OccupierPlace;
import jsettlers.common.images.ImageLink;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.position.ShortPoint2D;
import jsettlers.common.map.shapes.MapRectangle;
import jsettlers.common.mapobject.EMapObjectType;
import jsettlers.common.mapobject.IArrowMapObject;
import jsettlers.common.mapobject.IMapObject;
import jsettlers.common.mapobject.IStackMapObject;
import jsettlers.common.material.EMaterialType;
import jsettlers.common.movable.EDirection;
import jsettlers.common.movable.EMovableAction;
import jsettlers.common.movable.EMovableType;
import jsettlers.common.movable.ESoldierClass;
import jsettlers.common.movable.IGraphicsMovable;
import jsettlers.common.player.ECivilisation;
import jsettlers.common.player.IInGamePlayer;
import jsettlers.common.player.IPlayerable;
import jsettlers.graphics.image.Image;
import jsettlers.graphics.map.MapDrawContext;
import jsettlers.graphics.map.draw.Background;
import jsettlers.graphics.map.draw.ECommonLinkType;
import jsettlers.graphics.map.draw.ImageLinkMap;
import jsettlers.graphics.map.draw.ImageProvider;
import jsettlers.graphics.map.draw.MapObjectDrawer;
import jsettlers.graphics.map.draw.settlerimages.SettlerImageMap;
import jsettlers.graphics.map.firstperson.FirstPersonRendererProvider;
import jsettlers.graphics.map.firstperson.IFirstPersonRenderer;

/** Perspective view of the same live mesh and map objects used by the desktop overview. */
public final class LwjglFirstPersonRenderer implements IFirstPersonRenderer {
	private static final float EYE_HEIGHT = 2.15f;
	private static final int TERRAIN_RADIUS = 51;

	private final Path glbPath;
	private int uPass, uEye, uWaterFrame, uVisibility, uShadow, uHaze, terrainSampler;
	private static final int OBJECT = 0, TERRAIN = 1, SKY = 2, SHADOW = 3, HUD = 4, TARGET_RING = 5;
	private boolean initialized = false;
	private boolean initFailed = false;

	// GL objects
	private int program = -1;
	private int uBuildClip;
	private int uMvp = -1, uModel = -1, uUseTex = -1, uAlphaTest = -1, uUnlit = -1, uUseTorso = -1, uTorsoColor = -1;
	private int quadVao = -1;
	private final LiveSettlerTextureCache liveSettlers = new LiveSettlerTextureCache();
	private final Map<String, Integer> spriteTexCache = new HashMap<>();
	private final Map<String, int[]> spriteDimCache = new HashMap<>();
	private int mapWidth, mapHeight;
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
		BuildingPlacement placement;
		Construction construction;
		BuildingOccupiers occupiers;
	}

	private LoadedTypeModel loadTypeModel(IBuilding building, boolean primary) {
		EBuildingType type = building.getBuildingVariant().getType();
		boolean roman = building.getBuildingVariant().getCivilisation() == ECivilisation.ROMAN;
		boolean custom = primary && System.getProperty("jsettlers.fp.glb") != null;
		String key = building.getBuildingVariant().getCivilisation() + "_" + type + (custom ? "_custom" : "");
		if (typeCache.containsKey(key)) return typeCache.get(key);
		LoadedTypeModel result = null;
		try {
			Path p = roman ? modelsDir().resolve("roman_building_" + type.name().toLowerCase(Locale.ROOT) + ".glb") : null;
			if ((p == null || !java.nio.file.Files.exists(p)) && custom) {
				p = glbPath;
			}
			if (p != null && java.nio.file.Files.exists(p)) {
				GlbLoader.Model m = GlbLoader.load(p);
				result = new LoadedTypeModel();
				result.placement = BuildingPlacement.fit(m, building);
				if (result.placement != null) result.construction = new Construction(m, result.placement.scale);
				result.occupiers = BuildingOccupiers.fit(m, result.placement, building.getBuildingVariant());
				result.vao = glGenVertexArrays();
				glBindVertexArray(result.vao);
				upload(m.positions, 0, 3);
				upload(m.normals != null ? m.normals : new float[m.positions.length], 1, 3);
				upload(m.uvs != null ? m.uvs : new float[m.positions.length / 3 * 2], 2, 2);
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
						result.texture = tex;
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
	private ECivilisation buildingCiv;
	private float camX, camY; // tile coords
	private volatile String heldKey = null; // currently held movement key (lowercase), null = none
	private long lastFrameNanos = 0;
	private float yaw = -2.35f, pitch = -0.08f; // radians; yaw 0 = +x
	private float lastMouseX = -1, lastMouseY = -1;
	private int frames = 0;
	private boolean screenshotDone = false;
	private volatile CarryMaterialAction carryTarget;

	@Override
	public CarryMaterialAction carryTarget() {
		return carryTarget;
	}

	public LwjglFirstPersonRenderer(Path glbPath) {
		this.glbPath = glbPath;
	}

	@Override
	public void draw(GLDrawContext gl, IGraphicsGrid map, MapDrawContext context, Background background, int width, int height, boolean entering, IInGamePlayer player) {
		if (!(gl instanceof LWJGLDrawContext)) {
			return; // prototype targets the LWJGL/OpenGL desktop backend only
		}
		try {
			if (!initialized && !initFailed) {
				compileProgram();
				terrainSampler = glGenSamplers();
				glSamplerParameteri(terrainSampler, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
				glSamplerParameteri(terrainSampler, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
				initialized = true;
			}
			if (initFailed) return;
			if (entering || mapWidth != map.getWidth() || mapHeight != map.getHeight()) init(map, context, width, height);
			renderFrame(map, context, background, width, height, player);
		} catch (Throwable t) {
			initFailed = true;
			System.err.println("[FP] first-person renderer failed, staying in normal view unless toggled:");
			t.printStackTrace();
		} finally {
			// Our raw GL calls desync LWJGLDrawContext's binding caches.
			if (terrainSampler != 0) glBindSampler(0, 0);
			((LWJGLDrawContext) gl).resetBindingCaches();
		}
	}

	private volatile ShortPoint2D entryFocus;
	private volatile boolean walked;
	private final PovTransition transition = new PovTransition();
	private final PovTransition.Pose pose = new PovTransition.Pose();
	private volatile boolean animateNextEntry;
	private volatile boolean exitRequested;
	private volatile boolean exitRefreshMapFrame;
	private volatile boolean resumeRequested;
	private volatile boolean cancelRequested;
	private volatile float lastTransitionProgress = 1f;
	private volatile boolean exitCompleted;
	private float activeEyeCol, activeEyeRow;
	private float activeBillboardBoost = 1f;
	private float activeShadowScale = 1f;

	@Override
	public void prepareEntry(ShortPoint2D focus) {
		entryFocus = focus;
		walked = false;
		animateNextEntry = true;
		exitRequested = false;
		exitRefreshMapFrame = false;
		resumeRequested = false;
		cancelRequested = false;
		exitCompleted = false;
		lastTransitionProgress = 0f;
	}

	@Override
	public boolean requestExit(boolean refreshMapFrame) {
		if (isTyping() || PovTransition.durationSeconds() <= 0f) return false;
		resumeRequested = false;
		exitRefreshMapFrame |= refreshMapFrame;
		exitRequested = true;
		return true;
	}

	@Override
	public boolean resumeEntry() {
		if (!exitRequested && !transition.isExiting()) return false;
		exitRequested = false;
		exitRefreshMapFrame = false;
		exitCompleted = false;
		resumeRequested = true;
		return true;
	}

	@Override
	public boolean isExiting() {
		return exitRequested || transition.isExiting();
	}

	@Override
	public void cancelTransition() {
		animateNextEntry = false;
		exitRequested = false;
		exitRefreshMapFrame = false;
		resumeRequested = false;
		exitCompleted = false;
		cancelRequested = true;
		lastTransitionProgress = 1f;
	}

	@Override
	public float transitionProgress() {
		return lastTransitionProgress;
	}

	@Override
	public boolean consumeExitFinished() {
		if (!exitCompleted) return false;
		exitCompleted = false;
		return true;
	}

	@Override
	public ShortPoint2D walkedTo() {
		return walked ? new ShortPoint2D((int) camX, (int) camY) : null;
	}

	@Override
	public boolean isTyping() {
		return chat != null && chat.typing();
	}

	private void init(IGraphicsGrid map, MapDrawContext context, int width, int height) {
		ShortPoint2D focus = entryFocus;
		entryFocus = null;
		walked = false;
		// Start where the player currently looks (screen centre), not at an arbitrary building.
		centerX = map.getWidth() / 2;
		centerY = map.getHeight() / 2;
		if (context != null) {
			try {
				ShortPoint2D c = focus != null ? focus : context.getPositionOnScreen(width / 2f, height / 2f);
				if (c != null) {
					centerX = Math.max(0, Math.min(map.getWidth() - 1, c.x));
					centerY = Math.max(0, Math.min(map.getHeight() - 1, c.y));
				}
			} catch (Throwable ignored) {
			}
		}
		mapWidth = map.getWidth();
		mapHeight = map.getHeight();
		lastMouseX = lastMouseY = -1;
		lastFrameNanos = 0;
		walkAmount = walkPhase = 0;
		speechAnchor.reset();
		if (chat != null) chat.resetView();
		heldKey = null;
		if (FirstPersonRendererProvider.isMayorTargeted() && FirstPersonRendererProvider.hasMayor()) {
			centerX = (int) FirstPersonRendererProvider.getMayorX();
			centerY = (int) FirstPersonRendererProvider.getMayorY();
		}
		findBuilding(map);
		// Start at the current map centre and face the nearest local landmark.
		float distToBuilding = WorldGrid.distance(buildingX - centerX, buildingY - centerY);
		camX = centerX + 0.5f;
		camY = centerY + 0.5f;
		// Mayor avatar: spawn at the camera start; a targeted mayor becomes the camera position (his POV).
		if (!FirstPersonRendererProvider.hasMayor()) {
			MayorGround.spawn(map, centerX, centerY);
		}
		if (FirstPersonRendererProvider.isMayorTargeted() && FirstPersonRendererProvider.hasMayor()) {
			camX = FirstPersonRendererProvider.getMayorX();
			camY = FirstPersonRendererProvider.getMayorY();
		}
		if ((focus == null || map.isBuilding(centerX, centerY)) && buildingType != null && distToBuilding < 7f && !FirstPersonRendererProvider.isMayorTargeted()
				&& System.getProperty("jsettlers.fp.yawDeg") == null) {
			frameNearbyBuilding(map);
		}
		boolean atDoor = FirstPersonRendererProvider.isMayorTargeted() && distToBuilding < 4.5f;
		if (atDoor) {
			// When standing in a doorway, look out into the settlement.
			yaw = WorldGrid.angle(camX - buildingX - 0.5f, camY - buildingY - 0.5f);
		} else if (buildingType != null && distToBuilding <= 30f) {
			yaw = WorldGrid.angle(buildingX + 0.5f - camX, buildingY + 0.5f - camY);
		} else {
			yaw = (float) -Math.PI / 2f; // look north (-tileY)
		}
		pitch = !atDoor && buildingType != null && distToBuilding <= 12f ? 0.055f : -0.07f;
		String yawOverride = System.getProperty("jsettlers.fp.yawDeg");
		if (yawOverride != null) {
			yaw = (float) Math.toRadians(Double.parseDouble(yawOverride));
		}
		boolean animate = animateNextEntry;
		animateNextEntry = false;
		exitRequested = false;
		exitRefreshMapFrame = false;
		resumeRequested = false;
		cancelRequested = false;
		exitCompleted = false;
		if (animate) {
			transition.startEntry(map, context, width, height);
		} else {
			transition.snapToPov();
		}
		lastTransitionProgress = transition.progress();
		String dbg = "[FP] center tile=" + centerX + "," + centerY + " building=" + buildingType + "/" + buildingCiv
				+ " tile=" + buildingX + "," + buildingY + " cam=" + camX + "," + camY
				+ " pitch=" + pitch + " yaw=" + yaw;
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


	/** Pull the free camera back from a close facade. Never relocate the player's avatar. */
	private void frameNearbyBuilding(IGraphicsGrid map) {
		float bearing = WorldGrid.angle(centerX - buildingX, centerY - buildingY);
		for (int i = 0; i < 12; i++) {
			int sector = (i % 2 == 0 ? 1 : -1) * ((i + 1) / 2);
			double angle = bearing + sector * Math.PI / 6;
			int y = buildingY + Math.round((float) Math.sin(angle) * 10 / WorldGrid.ROW);
			int x = buildingX + Math.round((float) Math.cos(angle) * 10 + (y - buildingY) * 0.5f);
			if (x < 0 || y < 0 || x >= mapWidth || y >= mapHeight) continue;
			if (map.getVisibleStatus(x, y) <= CommonConstants.FOG_OF_WAR_EXPLORED
					|| map.getVisibleLandscapeTypeAt(x, y).isBlocking
					|| map.getMovableAt(x, y) != null || map.getVisibleMapObjectsAt(x, y) != null) continue;
			camX = x + 0.5f;
			camY = y + 0.5f;
			return;
		}
	}

	/** Nearest building to the screen-centre tile. */
	private void findBuilding(IGraphicsGrid map) {
		int w = map.getWidth(), h = map.getHeight();
		double bestScore = Double.MAX_VALUE;
		int bestX = -1, bestY = -1;
		EBuildingType bestType = null;
		ECivilisation bestCiv = null;
		for (int y = Math.max(0, centerY - 30); y < Math.min(h, centerY + 31); y++) {
			for (int x = Math.max(0, centerX - 30); x < Math.min(w, centerX + 31); x++) {
				IMapObject o = map.getVisibleMapObjectsAt(x, y);
				while (o != null) {
					if (o.getObjectType() == EMapObjectType.BUILDING && o instanceof IBuilding) {
						IBuilding b = (IBuilding) o;
						try {
							if (b.getBuildingVariant() != null) {
								double score = WorldGrid.distance(x - centerX, y - centerY);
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
			buildingX = centerX; buildingY = centerY; buildingType = null; buildingCiv = null;
		}
	}

	private void compileProgram() {
		String vert = WorldShader.source("world.vert");
		String frag = "#version 330 core\n" + WorldShader.source("daylight.glsl") + WorldShader.source("/go/graphics/swing/water.glsl") + WorldShader.source("world.frag");
		int vs = glCreateShader(GL_VERTEX_SHADER); glShaderSource(vs, vert); glCompileShader(vs);
		int fs = glCreateShader(GL_FRAGMENT_SHADER); glShaderSource(fs, frag); glCompileShader(fs);
		program = glCreateProgram();
		glAttachShader(program, vs); glAttachShader(program, fs); glLinkProgram(program);
		if (glGetProgrami(program, GL_LINK_STATUS) == 0)
			throw new RuntimeException("FP shader link failed: " + glGetProgramInfoLog(program));
		uPass = glGetUniformLocation(program, "uPass");
		uWaterFrame = glGetUniformLocation(program, "uWaterFrame");
		uEye = glGetUniformLocation(program, "uEye");
		uShadow = glGetUniformLocation(program, "uShadow");
		uHaze = glGetUniformLocation(program, "uHaze");
		uVisibility = glGetUniformLocation(program, "uVisibility");
		uMvp = glGetUniformLocation(program, "uMvp");
		uBuildClip = glGetUniformLocation(program, "uBuildClip");
		uModel = glGetUniformLocation(program, "uModel");
		uUseTex = glGetUniformLocation(program, "uUseTex");
		uAlphaTest = glGetUniformLocation(program, "uAlphaTest");
		uUnlit = glGetUniformLocation(program, "uUnlit");
		uUseTorso = glGetUniformLocation(program, "uUseTorso");
		uTorsoColor = glGetUniformLocation(program, "uTorsoColor");
	}

	private Path modelsDir() {
		return Path.of(System.getProperty("jsettlers.bird3d.models", "sprite3d-pipeline/output/roman/graphics-glb"));
	}

	private Path spritePath(String baseName) {
		Path parent = modelsDir().getParent();
		if (parent != null) {
			Path up = parent.resolve("graphics-upscaled").resolve(baseName + ".png");
			if (java.nio.file.Files.exists(up)) return up;
		}
		return modelsDir().resolve("sprites").resolve(baseName + ".png");
	}

	private Integer spriteTexture(String baseName) {
		String key = baseName;
		Integer cached = spriteTexCache.get(key);
		if (cached != null) return cached;
		try {
			BufferedImage img = baseName.startsWith("carry/") ? CarryHud.image(baseName)
					: ImageIO.read(spritePath(baseName).toFile());
			if (img == null) return null;
			return uploadSprite(key, img);
		} catch (Exception e) {
			return null;
		}
	}

	private int uploadSprite(String key, BufferedImage img) {
		Integer cached = spriteTexCache.get(key);
		if (cached != null) return cached;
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
	}

	private int quadVao() {
		if (quadVao != -1) return quadVao;
		quadVao = glGenVertexArrays();
		glBindVertexArray(quadVao);
		float[] pos = {-0.5f, 0, 0, 0.5f, 0, 0, 0.5f, 1, 0, -0.5f, 1, 0};
		float[] nor = {0, 0, 1, 0, 0, 1, 0, 0, 1, 0, 0, 1};
		float[] uv = {0, 1, 1, 1, 1, 0, 0, 0};
		upload(pos, 0, 3); upload(nor, 1, 3); upload(uv, 2, 2);
		int ibo = glGenBuffers(); glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, ibo);
		IntBuffer ib = BufferUtils.createIntBuffer(6); ib.put(new int[]{0, 1, 2, 0, 2, 3}); ib.flip();
		glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
		glBindVertexArray(0);
		return quadVao;
	}

	private float spriteAspect(String baseName, float fallback) {
		String key = baseName;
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

	/** Draw a live SettlerImage quad with dynamic player torso color; mvp must already be proj*view*model. */
	private void drawLiveSettler(LiveSettlerTextureCache.Entry entry, jsettlers.common.Color playerColor, Matrix4f mvp, Matrix4f modelMat) {
		if (entry == null) return;
		glUniformMatrix4fv(uModel, false, modelMat.get(direct16()));
		glUniformMatrix4fv(uMvp, false, mvp.get(direct16()));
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

	private int upload(float[] data, int attrib, int size) {
		int vbo = glGenBuffers();
		glBindBuffer(GL_ARRAY_BUFFER, vbo);
		FloatBuffer fb = BufferUtils.createFloatBuffer(data.length); fb.put(data); fb.flip();
		glBufferData(GL_ARRAY_BUFFER, fb, GL_STATIC_DRAW);
		glEnableVertexAttribArray(attrib);
		glVertexAttribPointer(attrib, size, GL_FLOAT, false, size * 4, 0);
		return vbo;
	}

	private final FloatBuffer matrixBuffer = BufferUtils.createFloatBuffer(16);

	private FloatBuffer direct16() {
		return matrixBuffer;
	}

	private void renderFrame(IGraphicsGrid map, MapDrawContext context, Background background, int width, int height, IInGamePlayer player) throws Exception {
		boolean mayorPov = FirstPersonRendererProvider.getGraphicsMode().isFirstPerson3D() && FirstPersonRendererProvider.isMayorTargeted() && FirstPersonRendererProvider.hasMayor();
		if (mayorPov) {
			camX = FirstPersonRendererProvider.getMayorX();
			camY = FirstPersonRendererProvider.getMayorY();
		}
		long now = System.nanoTime();
		float dt = lastFrameNanos == 0 ? 0f : Math.min(0.1f, (now - lastFrameNanos) / 1e9f);
		lastFrameNanos = now;
		if (cancelRequested) {
			cancelRequested = false;
			transition.snapToPov();
		}
		if (resumeRequested) {
			resumeRequested = false;
			transition.resumeEntry();
		}
		if (exitRequested) {
			exitRequested = false;
			boolean refresh = exitRefreshMapFrame;
			exitRefreshMapFrame = false;
			if (!transition.startExit(map, context, width, height, refresh)) {
				exitCompleted = true;
			}
		}
		transition.advance(dt);
		if (transition.consumeExitFinished()) {
			exitCompleted = true;
		}
		boolean transitioning = transition.isActive();
		MayorChat city = player != null ? chat : null;
		if (city != null) city.beginFrame(mayorPov && !transitioning, player, map);
		if (!transitioning) {
			updateHeldMovement(map, mayorPov, dt);
		} else {
			walkAmount = Math.max(0, walkAmount - 6 * dt);
		}
		float cx = camX - 0.5f, cy = camY - 0.5f;
		float eyeY = WorldGrid.height(map, cx, cy) + (mayorPov ? 1.48f : EYE_HEIGHT);
		Vector3f povEye = new Vector3f(WorldGrid.x(cx, cy), eyeY, WorldGrid.z(cy));
		transition.evaluate(map, povEye, yaw, pitch, width, height, pose);
		lastTransitionProgress = pose.progress;
		Vector3f eye = pose.eye;
		Vector3f dir = pose.dir;
		Matrix4f proj = pose.proj;
		Matrix4f view = pose.view;
		Matrix4f pv = pose.pv;
		activeEyeRow = eye.z / WorldGrid.ROW;
		activeEyeCol = eye.x + 0.5f * activeEyeRow;
		activeBillboardBoost = pose.billboardBoost;
		activeShadowScale = pose.shadowScale;
		float focusRow = pose.anchor.z / WorldGrid.ROW;
		float focusCol = pose.anchor.x + 0.5f * focusRow;
		float halfWorldH = pose.visibleHeight * 0.5f;
		float halfWorldW = halfWorldH * (width / (float) Math.max(1, height));
		int radiusY = Math.min(96, Math.max(TERRAIN_RADIUS, (int) Math.ceil(halfWorldH / (WorldGrid.ROW * (float) Math.sin(WorldGrid.PITCH))) + 8));
		int radiusX = Math.min(128, Math.max(TERRAIN_RADIUS, (int) Math.ceil(halfWorldW + radiusY * 0.5f) + 8));
		int minX = Math.max(0, (int) focusCol - radiusX), maxX = Math.min(mapWidth - 1, (int) focusCol + radiusX);
		int minY = Math.max(0, (int) focusRow - radiusY), maxY = Math.min(mapHeight - 1, (int) focusRow + radiusY);
		// MapRectangle rows move right by half a tile. Include the whole rectangular patch in its update area.
		int padding = (maxY - minY) / 2 + 1;
		BackgroundDrawHandle terrain = background.prepare(context, new MapRectangle(minX - padding, minY,
				maxX - minX + padding + 1, maxY - minY + 1));
		glViewport(0, 0, width, height);
		glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
		glEnable(GL_DEPTH_TEST);
		glUseProgram(program);
		glActiveTexture(GL_TEXTURE0);
		glUniform3f(uEye, pose.anchor.x, pose.anchor.y, pose.anchor.z);
		glUniform1f(uHaze, pose.haze);

		// Sky rays depend on camera rotation, never on its location.
		glUniform1i(uPass, SKY);
		Matrix4f sky = new Matrix4f(proj).mul(new Matrix4f(view).setTranslation(0, 0, 0)).invert();
		glUniformMatrix4fv(uMvp, false, sky.get(direct16()));
		glBindVertexArray(quadVao());
		glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0);

		glUniform1i(uPass, TERRAIN);
		glUniform1f(uWaterFrame, terrain.animationFrame);
		glUniform1i(uUseTex, 1);
		glBindTexture(GL_TEXTURE_2D, terrain.texture.getTextureId());
		// Linear filtering only for the perspective camera. Never mutate the shared 2D atlas.
		glBindSampler(0, terrainSampler);
		Matrix4f grid = new Matrix4f().m10(-0.5f).m11(0).m12(WorldGrid.ROW).m21(WorldGrid.HEIGHT).m22(0);
		glUniformMatrix4fv(uModel, false, grid.get(direct16()));
		glUniformMatrix4fv(uMvp, false, new Matrix4f(pv).mul(grid).get(direct16()));
		glBindVertexArray(terrain.getVertexArrayId());
		for (int y = minY; y < maxY; y++) {
			glDrawArrays(GL_TRIANGLES, 6 * (y * (mapWidth - 1) + minX), 6 * (maxX - minX));
		}
		glBindSampler(0, 0);
		glUniform1i(uPass, OBJECT);

		float billboardYaw = (float) (-Math.PI / 2 - pose.yaw);
		float modelYaw = BuildingPlacement.YAW + (float) Math.toRadians(Double.parseDouble(System.getProperty("jsettlers.fp.modelYawDeg", "0")));
		float figureScale = Float.parseFloat(System.getProperty("jsettlers.fp.figureSpriteScale", "1.0"));
		float figureHeight = Float.parseFloat(System.getProperty("jsettlers.fp.figureSpriteHeight", "0"));
		float itemScale = Float.parseFloat(System.getProperty("jsettlers.fp.itemSpriteScale", "1.0"));
		float itemWidth = Float.parseFloat(System.getProperty("jsettlers.fp.itemSpriteWidth", "0"));
		float maxObjDist = Math.max(44f, pose.visibleHeight * 1.35f + 16f);
		float maxObjDistSq = maxObjDist * maxObjDist;
		int tick = ((int) System.currentTimeMillis() / 100) & 0x7fffffff;
		for (int y = minY; y <= maxY; y++) {
			for (int x = minX; x <= maxX; x++) {
				float wx = WorldGrid.x(x, y), wz = WorldGrid.z(y);
				float adx = wx - pose.anchor.x, adz = wz - pose.anchor.z;
				float edx = wx - eye.x, edz = wz - eye.z;
				if (adx * adx + adz * adz > maxObjDistSq || edx * dir.x + edz * dir.z < -8) continue;
				byte visibility = map.getVisibleStatus(x, y);
				if (visibility <= 0) continue;
				boolean clear = visibility > CommonConstants.FOG_OF_WAR_EXPLORED;
				IGraphicsMovable movable = clear ? map.getMovableAt(x, y) : null;
				IMapObject object = map.getVisibleMapObjectsAt(x, y);
				boolean border = clear && map.isBorder(x, y) && map.getPlayerAt(x, y) != null;
				if (object == null && movable == null && !border) continue;
				glUniform1f(uVisibility, visibility / (float) CommonConstants.FOG_OF_WAR_VISIBLE);
				if (movable != null && !movable.getMovableType().isShip() && movable.getPlayer() != null) {
					drawWalker(map, pv, movable, x, y, billboardYaw, figureScale, figureHeight,
							!transitioning && city != null && movable.getPlayer().getPlayerId() == player.getPlayerId() ? city : null);
				}
				if (border) {
					Color color = MapDrawContext.getPlayerColor(map.getPlayerAt(x, y).getPlayerId());
					billboard(map, pv, WorldSprites.border(), color, x, y, billboardYaw, 1f, 0);
				}
				for (; object != null; object = object.getNextObject()) {
					if (object.getObjectType() == EMapObjectType.BUILDING && object instanceof IBuilding) {
						drawBuilding(map, pv, (IBuilding) object, x, y, modelYaw, billboardYaw);
						continue;
					}
					if (object.getObjectType() == EMapObjectType.TREE_DEAD) {
						drawFallingTree(map, pv, x, y, billboardYaw, object.getStateProgress());
						continue;
					}
					if (object.getObjectType() == EMapObjectType.ARROW && object instanceof IArrowMapObject) {
						drawArrow(map, pv, (IArrowMapObject) object, billboardYaw);
						continue;
					}
					Image image = WorldSprites.image(object, x, y, tick);
					if (image == null) continue;
					if (object.getObjectType() == EMapObjectType.STONE
							|| object.getObjectType() == EMapObjectType.CUT_OFF_STONE) {
						int capacity = object.getObjectType() == EMapObjectType.CUT_OFF_STONE
								? 0 : Math.round(object.getStateProgress());
						drawStone(map, pv, image, capacity, x, y);
						continue;
					}
					if (object instanceof IStackMapObject) {
						drawPile(map, pv, (IStackMapObject) object, image, x, y, billboardYaw, itemScale, itemWidth);
					} else {
						Color tint = Color.WHITE;
						if ((object.getObjectType() == EMapObjectType.GHOST
								|| object.getObjectType() == EMapObjectType.SPELL_EFFECT)
								&& object instanceof IPlayerable && ((IPlayerable) object).getPlayer() != null) {
							tint = MapDrawContext.getPlayerColor(((IPlayerable) object).getPlayer().getPlayerId());
						}
						billboard(map, pv, image, tint, x, y, billboardYaw, 1, 0);
					}
				}
			}
		}
		glUniform1f(uVisibility, 1);
		if ((!mayorPov || pose.progress < 0.85f) && FirstPersonRendererProvider.hasMayor()) {
			float mx = FirstPersonRendererProvider.getMayorX() - 0.5f, my = FirstPersonRendererProvider.getMayorY() - 0.5f;
			Image avatar = SettlerImageMap.getInstance().getImageForSettler(FirstPersonRendererProvider.getMayorCivilisation(),
					EMovableType.PIONEER, EMovableAction.NO_ACTION, EMaterialType.NO_MATERIAL,
					WorldGrid.frame(EDirection.SOUTH_EAST, activeEyeCol - mx, activeEyeRow - my), 0f);
			billboard(map, pv, avatar, MapDrawContext.getPlayerColor(FirstPersonRendererProvider.getMayorPlayerId()),
					mx, my, billboardYaw, figureScale, figureHeight);
			if (!mayorPov) {
				String labelKey = "__mayor_label__";
				if (!spriteTexCache.containsKey(labelKey)) {
					uploadSprite(labelKey, ChatPanel.nameplate("Bürgermeister"));
				}
				int[] sz = spriteDimCache.get(labelKey);
				if (sz != null && sz[1] > 0) {
					LiveSettlerTextureCache.Entry entry = liveSettlers.get(avatar);
					float avatarH = (figureHeight > 0 ? figureHeight
							: (entry != null ? entry.height * figureScale / WorldGrid.PIXELS : 1.0f)) * activeBillboardBoost;
					float lh = 0.34f;
					float lw = lh * ((float) sz[0] / sz[1]);
					float ground = WorldGrid.height(map, mx, my);
					Matrix4f lm = new Matrix4f().translate(WorldGrid.x(mx, my), ground + avatarH + 0.14f, WorldGrid.z(my))
							.rotateY(billboardYaw).scale(lw, lh, 1);
					glUniform1i(uPass, HUD);
					drawSprite(labelKey, new Matrix4f(pv).mul(lm), lm);
					glUniform1i(uPass, OBJECT);
				}
			}
		}
		EMaterialType held = player == null ? EMaterialType.NO_MATERIAL : player.getCarriedMaterial();
		carryTarget = transitioning || player == null ? null : CarryTarget.find(map, player.getPlayerId(), held, cx, cy, yaw, pitch);
		if (!transitioning && (city == null || !city.typing())) drawCarry(map, pv, width, height, held, carryTarget);
		if (!transitioning && city != null) drawChat(city.finishFrame(), pv, dt, width, height);
		glBindVertexArray(0);
		glUseProgram(0);
		frames++;
		String shot = System.getProperty("jsettlers.fp.screenshot");
		if (shot != null && !screenshotDone && !transitioning && frames >= 8) {
			writeScreenshot(shot, width, height);
			screenshotDone = true;
		}
	}

	private void drawWalker(IGraphicsGrid map, Matrix4f pv, IGraphicsMovable mv, float x, float y, float yaw, float scale, float height, MayorChat city) {
		float progress = mv.getMoveProgress();
		if (mv.getAction() == EMovableAction.WALKING) {
			x -= mv.getDirection().gridDeltaX * (1 - progress);
			y -= mv.getDirection().gridDeltaY * (1 - progress);
			progress = progress / 2 + (mv.isRightstep() ? 0.5f : 0f);
		}
		EDirection frame = WorldGrid.frame(mv.getDirection(), activeEyeCol - x, activeEyeRow - y);
		Image image = SettlerImageMap.getInstance().getImageForSettler(mv.getPlayer().getCivilisation(), mv.getMovableType(),
				mv.getAction(), mv.getMaterial(), frame, progress);
		Color color = MapDrawContext.getPlayerColor(mv.getPlayer().getPlayerId());
		if (mv.getMovableType() == EMovableType.DONKEY || mv.getMovableType() == EMovableType.WHITEFLAGGED_DONKEY) {
			drawDonkey(map, pv, image, frame, mv.getDirection(), x, y, color, scale, height);
		} else {
			billboard(map, pv, image, color, x, y, yaw, scale, height);
			if (city != null && mv.isAlive()) {
				float dx = WorldGrid.x(x - camX + .5f, y - camY + .5f), dz = WorldGrid.z(y - camY + .5f);
				if (dx*dx + dz*dz > 144) return;
				LiveSettlerTextureCache.Entry entry = liveSettlers.get(image);
				if (entry == null) return;
				float h = height > 0 ? height : entry.height * scale / WorldGrid.PIXELS;
				float wx = WorldGrid.x(x, y), wy = WorldGrid.height(map, x, y) + h, wz = WorldGrid.z(y);
				org.joml.Vector4f head = pv.transform(new org.joml.Vector4f(wx, wy, wz, 1));
				if (head.w <= 0 || Math.abs(head.x) > head.w || head.y < -head.w) return;
				float fx = (float)Math.cos(this.yaw), fz = (float)Math.sin(this.yaw);
				city.see(mv, dx*fx + dz*fz, dx*fz - dz*fx, .5f+.5f*head.x/head.w, .5f+.5f*head.y/head.w, wx, wy, wz);
			}
		}
	}

	private void drawArrow(IGraphicsGrid map, Matrix4f pv, IArrowMapObject arrow, float billboardYaw) {
		float progress = Math.max(0f, Math.min(1f, arrow.getStateProgress()));
		float sx = arrow.getSourceX(), sy = arrow.getSourceY();
		float tx = arrow.getTargetX(), ty = arrow.getTargetY();
		float ax = sx + progress * (tx - sx);
		float ay = sy + progress * (ty - sy);
		EDirection dir = WorldGrid.frame(arrow.getDirection(), activeEyeCol - ax, activeEyeRow - ay);
		Image image = WorldSprites.arrow(dir, progress);
		LiveSettlerTextureCache.Entry entry = liveSettlers.get(image);
		if (entry == null) return;
		float baseH = entry.height / WorldGrid.PIXELS;
		float w = baseH * entry.width / entry.height;
		float h = baseH * activeBillboardBoost;
		float startGround = WorldGrid.height(map, sx, sy);
		float targetGround = WorldGrid.height(map, tx, ty);
		float ground = startGround + progress * (targetGround - startGround);
		float yOffset = 0f;
		if (progress < 1f) {
			float dist = WorldGrid.distance(tx - sx, ty - sy);
			float arcPeak = Math.min(1.8f, 0.22f * dist);
			yOffset = 0.55f * (1f - progress) + arcPeak * 4f * progress * (1f - progress);
		}
		float wx = WorldGrid.x(ax, ay), wz = WorldGrid.z(ay);
		Matrix4f transform = new Matrix4f().translate(wx, ground + yOffset, wz).rotateY(billboardYaw).scale(w, h, 1);
		drawLiveSettler(entry, Color.WHITE, new Matrix4f(pv).mul(transform), transform);
	}

	private void billboard(IGraphicsGrid map, Matrix4f pv, Image image, Color color, float x, float y, float yaw, float scale, float height) {
		LiveSettlerTextureCache.Entry entry = liveSettlers.get(image);
		if (entry == null) return;
		float baseH = height > 0 ? height : entry.height * scale / WorldGrid.PIXELS;
		float w = baseH * entry.width / entry.height;
		float h = baseH * activeBillboardBoost;
		float ground = WorldGrid.height(map, x, y);
		float wx = WorldGrid.x(x, y), wz = WorldGrid.z(y);
		shadow(pv, wx, ground, wz, Math.min(w * 0.6f, baseH * 0.52f), 0.48f);
		Matrix4f transform = new Matrix4f().translate(wx, ground, wz).rotateY(yaw).scale(w, h, 1);
		drawLiveSettler(entry, color, new Matrix4f(pv).mul(transform), transform);
	}

	private volatile MayorChat chat;
	private final SpeechAnchor speechAnchor = new SpeechAnchor();
	private final String[] panelText = new String[3];
	private final Map<Long, String> bubbleTexKeys = new HashMap<>();

	public void startCity(jsettlers.common.menu.IStartedGame game) {
		FirstPersonRendererProvider.resetCitySignals();
		chat = new MayorChat(Path.of(System.getProperty("user.home"), ".jsettlers", "citizens.sqlite"), game.getGameTimeProvider(), game.getInGamePlayer());
	}

	public boolean chatKey(java.awt.event.KeyEvent event) {
		MayorChat city = chat;
		if (city == null || !FirstPersonRendererProvider.isMayorTargeted()
				|| !FirstPersonRendererProvider.isFirstPerson3DEnabled()) return false;
		if (!city.key(event)) return false;
		heldKey = null;
		return true;
	}

	private void drawChat(MayorChat.Overlay overlay, Matrix4f pv, float dt, int width, int height) {
		if (overlay == null) {
			pruneBubbleTextures(Set.of());
			return;
		}
		glDepthMask(false);
		glDisable(GL_DEPTH_TEST);
		glUniform1i(uPass, HUD);
		float unit = Math.min(width / 1000f, height / 720f);
		Matrix4f screen = new Matrix4f().ortho2D(0, width, 0, height);

		overlay.stream.advance(dt, overlay.paused);
		long nanos = System.nanoTime();
		org.joml.Vector4f clip = new org.joml.Vector4f();
		List<ChatStream.Placement> placements = overlay.stream.layout(width, height, unit, overlay.paused ? 0f : dt, nanos,
				(wx, wy, wz, out) -> {
					pv.transform(clip.set(wx, wy, wz, 1f));
					if (clip.w <= 0.05f) return false;
					out[0] = (0.5f + 0.5f * clip.x / clip.w) * width;
					out[1] = (0.5f + 0.5f * clip.y / clip.w) * height;
					return true;
				},
				(bubble, out) -> {
					String key = ensureBubbleTexture(bubble);
					int[] size = spriteDimCache.get(key);
					out[0] = size[0] * unit * 0.5f;
					out[1] = size[1] * unit * 0.5f;
				});

		glUniform1f(uVisibility, 1f);
		for (ChatStream.StreetGroup group : overlay.groups) {
			int dots = group.focused ? 0 : 1 + (int) Math.floorMod(nanos / 480_000_000L, 3);
			String marker = "chat/marker/" + group.color + "/" + dots;
			if (!spriteTexCache.containsKey(marker)) uploadSprite(marker, ChatPanel.marker(group.color, dots));
			if (group.focused) {
				drawMarker(marker, screen, group.firstX * width, group.firstY * height, unit);
				if (group.firstX != group.secondX || group.firstY != group.secondY)
					drawMarker(marker, screen, group.secondX * width, group.secondY * height, unit);
			} else {
				float x = group.x * width, y = group.y * height;
				boolean covered = false;
				for (ChatStream.Placement bubble : placements) {
					if (Math.abs(bubble.x - x) < bubble.w * .5f + 15f * unit
							&& y + 20f * unit > bubble.y && y < bubble.y + bubble.h) {
						covered = true;
						break;
					}
				}
				if (!covered) drawMarker(marker, screen, x, y, unit);
			}
		}

		for (ChatStream.Placement p : placements) {
			String key = ensureBubbleTexture(p.bubble);
			if (p.pointerAlpha > 0.005f) {
				float base = p.y + 3f * unit;
				boolean street = p.bubble.group instanceof ChatStream.StreetGroup;
				float tip = street ? p.headY + 13f * unit : Math.max(p.headY + 4f * unit, base - 46f * unit);
				if (base > tip + 2f * unit) {
					float reach = Math.max(0f, p.w * 0.5f - 20f * unit);
					float root = p.x + Math.max(-reach, Math.min(reach, p.headX - p.x));
					int color = p.bubble.color();
					String pointer = "chat/pointer/" + color;
					if (!spriteTexCache.containsKey(pointer)) uploadSprite(pointer, ChatPanel.pointer(color));
					glUniform1f(uVisibility, p.pointerAlpha);
					Matrix4f tail = new Matrix4f().translation(p.headX, tip, 0).scale((street ? 13f : 22f) * unit, base - tip, 1).m10(root - p.headX);
					drawSprite(pointer, new Matrix4f(screen).mul(tail), new Matrix4f());
				}
			}
			glUniform1f(uVisibility, p.alpha);
			drawSprite(key, new Matrix4f(screen).translate(p.x, p.y, 0).scale(p.w, p.h, 1), new Matrix4f());
		}

		glUniform1f(uVisibility, 1f);
		if (overlay.hint != null) panel(overlay.hint, 2, screen, width, height, unit * 0.90f);
		if (overlay.input != null) panel(overlay.input, 1, screen, width, height, unit);

		Set<Long> liveIds = new HashSet<>();
		for (ChatStream.Bubble b : overlay.stream.activeBubbles()) liveIds.add(b.id);
		pruneBubbleTextures(liveIds);

		glUniform1i(uPass, OBJECT);
		glEnable(GL_DEPTH_TEST);
		glDepthMask(true);
	}

	private void drawMarker(String key, Matrix4f screen, float x, float y, float unit) {
		Matrix4f pos = new Matrix4f(screen).translate(x, y + 2f * unit, 0).scale(28f * unit, 16f * unit, 1);
		drawSprite(key, pos, new Matrix4f());
	}

	private String ensureBubbleTexture(ChatStream.Bubble bubble) {
		String key = bubbleTexKeys.get(bubble.id);
		if (key != null && spriteDimCache.containsKey(key)) return key;
		key = "chat/b/" + bubble.id;
		uploadSprite(key, ChatPanel.paint(bubble.speakerName, bubble.text, false, bubble.color()));
		bubbleTexKeys.put(bubble.id, key);
		return key;
	}

	private void pruneBubbleTextures(Set<Long> liveIds) {
		if (bubbleTexKeys.isEmpty()) return;
		Iterator<Map.Entry<Long, String>> it = bubbleTexKeys.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<Long, String> entry = it.next();
			if (!liveIds.contains(entry.getKey())) {
				String key = entry.getValue();
				Integer tex = spriteTexCache.remove(key);
				spriteDimCache.remove(key);
				if (tex != null) glDeleteTextures(tex);
				it.remove();
			}
		}
	}

	private void panel(String text, int slot, Matrix4f screen, int width, int height, float unit) {
		String key = slot == 1 ? "chat/input" : "chat/hint";
		if (!text.equals(panelText[slot])) {
			BufferedImage image = ChatPanel.paint(text, slot == 1);
			Integer previous = spriteTexCache.remove(key);
			if (previous != null) glDeleteTextures(previous);
			uploadSprite(key, image);
			panelText[slot] = text;
		}
		int[] size = spriteDimCache.get(key);
		float w = size[0] * unit * .5f, h = size[1] * unit * .5f;
		float x = width * .5f;
		float y = slot == 2 ? height * .018f : height * .06f;
		drawSprite(key, new Matrix4f(screen).translate(x, y, 0).scale(w, h, 1), new Matrix4f());
	}

	private float walkPhase, walkAmount;

	private void drawCarry(IGraphicsGrid map, Matrix4f pv, int width, int height, EMaterialType held, CarryMaterialAction target) {
		boolean full = held != EMaterialType.NO_MATERIAL;
		if (!full && target == null) return;
		glDepthMask(false);
		if (target != null) {
			int x = target.getPosition().x, y = target.getPosition().y;
			Matrix4f ring = GroundItem.ground(map, x, y).translate(0, .029f, 0)
					.rotateX(-(float) Math.PI / 2).translate(0, -0.5f, 0);
			glUniform1i(uPass, TARGET_RING);
			glUniformMatrix4fv(uModel, false, ring.get(direct16()));
			glUniformMatrix4fv(uMvp, false, new Matrix4f(pv).mul(ring).get(direct16()));
			glBindVertexArray(quadVao());
			glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0);
		}
		glDisable(GL_DEPTH_TEST);
		glUniform1i(uPass, HUD);
		Matrix4f screen = new Matrix4f().ortho2D(0, width, 0, height);
		float unit = Math.min(width / 1000f, height / 720f);
		drawSprite(!full ? "carry/pick" : target == null ? "carry/blocked" : "carry/drop",
				new Matrix4f(screen).translate(width * .5f, height * .095f, 0).scale(212 * unit, 38 * unit, 1), new Matrix4f());
		if (full) {
			boolean useOriginalWood = held == EMaterialType.TRUNK || held == EMaterialType.PLANK;
			String item = "roman_item_" + held.name().toLowerCase(Locale.ROOT);
			boolean painted = !useOriginalWood && spriteTexture(item) != null;
			LiveSettlerTextureCache.Entry fallback = painted ? null : liveSettlers.get(WorldSprites.singleItem(held));
			if (painted || fallback != null) {
				float aspect = painted ? spriteAspect(item, 1) : (float) fallback.width / fallback.height;
				float h = Math.min(400, 420 / aspect);
				float bob = 15 * walkAmount * (float) Math.sin(walkPhase);
				Matrix4f view = screen.translate(width * .74f, 0, 0).scale(unit, unit, 1)
						.translate(0, 122 + bob, 0).scale(h * aspect, h, 1);
				if (painted) drawSprite(item, view, new Matrix4f());
				else drawLiveSettler(fallback, Color.WHITE, view, new Matrix4f());
			}
		}
		glUniform1i(uPass, OBJECT);
		glEnable(GL_DEPTH_TEST);
		glDepthMask(true);
	}

	private final Map<LiveSettlerTextureCache.Entry, LoadedTypeModel> donkeyFrames = new HashMap<>();
	private final Map<LiveSettlerTextureCache.Entry, LoadedTypeModel> stoneFrames = new HashMap<>();
	private LoadedTypeModel logs, planks;

	private LoadedTypeModel uploadMesh(SpriteMesh mesh, int texture) {
		LoadedTypeModel model = new LoadedTypeModel();
		model.vao = glGenVertexArrays();
		model.texture = texture;
		model.indexCount = mesh.indices.length;
		glBindVertexArray(model.vao);
		upload(mesh.positions, 0, 3);
		upload(mesh.normals, 1, 3);
		upload(mesh.uv, 2, 2);
		glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, glGenBuffers());
		glBufferData(GL_ELEMENT_ARRAY_BUFFER, mesh.indices, GL_STATIC_DRAW);
		glBindVertexArray(0);
		return model;
	}

	private void drawMesh(Matrix4f pv, Matrix4f model, LoadedTypeModel mesh) {
		glUniformMatrix4fv(uModel, false, model.get(direct16()));
		glUniformMatrix4fv(uMvp, false, new Matrix4f(pv).mul(model).get(direct16()));
		glBindVertexArray(mesh.vao);
		glUniform1i(uUseTex, mesh.texture != -1 ? 1 : 0);
		if (mesh.texture != -1) glBindTexture(GL_TEXTURE_2D, mesh.texture);
		glDrawElements(GL_TRIANGLES, mesh.indexCount, GL_UNSIGNED_INT, 0);
	}

	private void drawDonkey(IGraphicsGrid map, Matrix4f pv, Image image, EDirection frame, EDirection heading,
			float x, float y, Color color, float scale, float height) {
		LiveSettlerTextureCache.Entry entry = liveSettlers.get(image);
		if (entry == null) return;
		LoadedTypeModel mesh = donkeyFrames.computeIfAbsent(entry, e -> uploadMesh(SpriteMesh.donkey(e, frame), e.texture));
		// Use a single pixel scale across the walk cycle, including raised hooves.
		float pixel = height > 0 ? height / 32 : scale / WorldGrid.PIXELS;
		Matrix4f ground = GroundItem.ground(map, x, y);
		float bearing = WorldGrid.angle(activeEyeCol - x, activeEyeRow - y);
		shadow(pv, new Matrix4f(ground).rotateY(-WorldGrid.angle(heading.gridDeltaX, heading.gridDeltaY))
				.rotateX(-(float)Math.PI/2).scale(38*pixel, 18*pixel, 1).translate(0, -.5f, 0), .62f);
		Matrix4f model = ground.rotateY((float)Math.PI/2 - bearing).scale(pixel);
		glUniform1i(uAlphaTest, 1);
		glUniform1i(uUnlit, 1);
		glUniform1i(uUseTorso, 1);
		glUniform3f(uTorsoColor, color.getRed(), color.getGreen(), color.getBlue());
		drawMesh(pv, model, mesh);
		glUniform1i(uUseTorso, 0);
		glUniform1i(uAlphaTest, 0);
		glUniform1i(uUnlit, 0);
	}

	private LoadedTypeModel woodMesh(EMaterialType type) {
		boolean round = type == EMaterialType.TRUNK;
		LoadedTypeModel mesh = round ? logs : planks;
		if (mesh == null) {
			String texKey = round ? "wood/trunk" : "wood/plank";
			int texture = uploadSprite(texKey, WoodPile.texture(round, WorldSprites.singleItem(type)));
			mesh = uploadMesh(round ? SpriteMesh.log() : SpriteMesh.plank(), texture);
			if (round) logs = mesh;
			else planks = mesh;
		}
		return mesh;
	}

	private boolean drawWood(IGraphicsGrid map, Matrix4f pv, EMaterialType type, int count,
			int x, int y, float scale, float width) {
		boolean round = type == EMaterialType.TRUNK;
		LoadedTypeModel mesh = woodMesh(type);
		float length = width > 0 ? width : (round ? WoodPile.LOG_LENGTH : WoodPile.PLANK_LENGTH) * scale;
		Matrix4f ground = GroundItem.ground(map, x, y).scale(length);
		int perLayer = WoodPile.perLayer(round);
		float shadowDepth = count > perLayer
				? 1.25f
				: Math.max(0.55f, (Math.min(count, perLayer) - 1) * WoodPile.pitch(round) + WoodPile.breadth(round) + 0.34f);
		shadow(pv, new Matrix4f(ground).rotateY(WoodPile.baseYaw(round)).rotateX(-(float) Math.PI / 2)
				.scale(1.28f, shadowDepth, 1).translate(0.04f, -0.5f, 0), 0.78f);
		for (WoodPile.Piece piece : WoodPile.layout(round, count)) {
			Matrix4f model = new Matrix4f(ground)
					.rotateY(piece.yaw)
					.translate(piece.alongOffset, piece.rise, piece.sideOffset)
					.scale(1, piece.thickness, piece.breadth);
			drawMesh(pv, model, mesh);
		}
		return true;
	}

	private void drawFallingTree(IGraphicsGrid map, Matrix4f pv, int x, int y, float yaw, float progress) {
		int frame = MapObjectDrawer.fallingTreeFrame(progress);
		LiveSettlerTextureCache.Entry entry = liveSettlers.get(MapObjectDrawer.fallingTreeImage(x, y, frame));
		if (entry == null) return;
		Matrix4f ground = GroundItem.ground(map, x, y).rotateY(yaw);
		Matrix4f model = GroundItem.fallingTree(ground, entry, frame, activeBillboardBoost);
		float w = entry.width / WorldGrid.PIXELS;
		shadow(pv, new Matrix4f(ground).translate((entry.left + entry.width * .5f) / WorldGrid.PIXELS, 0, 0)
				.rotateX(-(float) Math.PI / 2).scale(w, w * .6f, 1).translate(0, -.25f, 0), .46f);
		drawLiveSettler(entry, Color.WHITE, new Matrix4f(pv).mul(model), model);
	}

	private void drawStone(IGraphicsGrid map, Matrix4f pv, Image image, int capacity, int x, int y) {
		LiveSettlerTextureCache.Entry entry = liveSettlers.get(image);
		if (entry == null) return;
		LoadedTypeModel mesh = stoneFrames.computeIfAbsent(entry,
				e -> uploadMesh(StoneFormation.buildMesh(e, image), e.texture));
		Matrix4f ground = GroundItem.ground(map, x, y);
		float s = StoneFormation.shadowScale(capacity);
		shadow(pv, new Matrix4f(ground).rotateX(-(float) Math.PI / 2)
				.scale(s * 1.15f, s * 1.02f, 1).translate(0.05f, -0.5f, 0), 0.70f);
		glUniform1i(uAlphaTest, 1);
		glUniform1i(uUnlit, 1);
		drawMesh(pv, ground, mesh);
		glUniform1i(uAlphaTest, 0);
		glUniform1i(uUnlit, 0);
	}

	private void drawPile(IGraphicsGrid map, Matrix4f pv, IStackMapObject stack, Image image,
			int x, int y, float yaw, float scale, float width) {
		EMaterialType type = stack.getMaterialType();
		if ((type == EMaterialType.TRUNK || type == EMaterialType.PLANK)
				&& drawWood(map, pv, type, stack.getSize(), x, y, scale, width)) return;
		LiveSettlerTextureCache.Entry entry = liveSettlers.get(image);
		if (entry == null) return;
		float w = width > 0 ? width : entry.width * scale * .65f / WorldGrid.PIXELS;
		float h = w * entry.height / entry.width;
		float tilt = GroundItem.tilt(stack.getMaterialType(), stack.getSize());
		float depth = h * (float) Math.sin(tilt);
		Matrix4f base = GroundItem.ground(map, x, y).rotateY(yaw);
		// Centre the projected footprint over the actual tile, including on slopes.
		shadow(pv, new Matrix4f(base).rotateX(-(float)Math.PI/2)
				.scale(w * 1.32f, Math.max(w * .68f, depth * 1.3f), 1).translate(0, -.5f, 0), .69f);
		Matrix4f sprite = base.translate(0, .008f, depth * .5f).rotateX(-tilt).scale(w, h, 1);
		drawLiveSettler(entry, Color.WHITE, new Matrix4f(pv).mul(sprite), sprite);
	}

	private void shadow(Matrix4f pv, float x, float ground, float z, float size, float opacity) {
		Matrix4f transform = new Matrix4f().translate(x + size * 0.35f, ground + 0.02f, z + size * 0.65f)
				.rotateX(-(float) Math.PI / 2).scale(size * 2.6f, size * 1.8f, 1);
		shadow(pv, transform, opacity);
	}

	private void shadow(Matrix4f pv, Matrix4f transform, float opacity) {
		glUniform1i(uPass, SHADOW);
		glUniform1f(uShadow, opacity * activeShadowScale);
		glUniformMatrix4fv(uModel, false, transform.get(direct16()));
		glUniformMatrix4fv(uMvp, false, new Matrix4f(pv).mul(transform).get(direct16()));
		glBindVertexArray(quadVao());
		glDepthMask(false);
		glDrawElements(GL_TRIANGLES, 6, GL_UNSIGNED_INT, 0);
		glDepthMask(true);
		glUniform1i(uPass, OBJECT);
	}

	private void drawBuilding(IGraphicsGrid map, Matrix4f pv, IBuilding b, int x, int y, float yaw, float billboardYaw) {
		float progress = b.getStateProgress();
		if (b.getBuildingVariant() == null || progress <= 0) return;
		boolean buildingSite = progress < .99f;
		EBuildingType type = b.getBuildingVariant().getType();
		float ground = WorldGrid.height(map, x, y);
		float wx = WorldGrid.x(x, y), wz = WorldGrid.z(y);
		LoadedTypeModel lm = null;
		if (FirstPersonRendererProvider.getGraphicsMode().usesGlbBuildings()) {
			lm = loadTypeModel(b, x == buildingX && y == buildingY);
		}
		if (buildingSite && (lm == null || lm.construction == null)) {
			drawSiteSprites(map, pv, b, x, y, billboardYaw, progress);
			return;
		}
		if (lm == null) {
			// A missing mesh must not erase a house or substitute an unrelated building.
			ImageLink[] links = b.getBuildingVariant().getImages();
			if (links.length == 0) return;
			Image image = ImageProvider.getInstance().getImage(links[0]);
			if (FirstPersonRendererProvider.isUpscaledEnabled() && b.getBuildingVariant().getCivilisation() == ECivilisation.ROMAN) {
				String base = "roman_building_" + type.name().toLowerCase(Locale.ROOT);
				if (spriteTexture(base) != null) {
					float h = image.getHeight() / WorldGrid.PIXELS * Float.parseFloat(System.getProperty("jsettlers.fp.buildingSpriteScale", "1.0"));
					Matrix4f mm = new Matrix4f().translate(wx, ground, wz).rotateY(billboardYaw).scale(h * spriteAspect(base, 1), h, 1);
					drawSprite(base, new Matrix4f(pv).mul(mm), mm);
					return;
				}
			}
			billboard(map, pv, image, Color.WHITE, x, y, billboardYaw, 1, 0);
			return;
		}
		Matrix4f mm = new Matrix4f().translate(wx, ground, wz);
		if (lm.placement != null) {
			lm.placement.apply(mm, yaw);
		} else {
			float[] fp = footprints().get(type.name().toLowerCase(Locale.ROOT));
			float ox = fp != null ? (fp[0] + fp[1]) / 2 : 0, oy = fp != null ? (fp[2] + fp[3]) / 2 : 0;
			mm.translate(WorldGrid.x(ox, oy), 0, WorldGrid.z(oy)).rotateY(yaw).scale(fp == null ? 1 : (fp[1] - fp[0] + 1) / 2);
		}
		shadow(pv, mm.m30(), ground, mm.m32(), lm.placement == null ? 2 : lm.placement.scale * 1.5f, 0.65f);
		if (buildingSite) {
			Construction site = lm.construction;
			glUniform2f(uBuildClip, 1, ground + site.builtHeight(progress));
			drawMesh(pv, mm, lm);
			glUniform2f(uBuildClip, 0, 0);
			Matrix4f base = new Matrix4f().translation(wx + lm.placement.dx, ground, wz + lm.placement.dz).rotateY(yaw);
			drawScaffold(map, pv, base, site, progress);
			return;
		}
		drawMesh(pv, mm, lm);
		if (b instanceof IBuilding.IOccupied && lm.occupiers != null
				&& map.getVisibleStatus(x, y) > CommonConstants.FOG_OF_WAR_EXPLORED) {
			drawBuildingOccupiers(pv, (IBuilding.IOccupied) b, lm.occupiers, wx, ground, wz, billboardYaw);
		}
	}

	private void drawScaffold(IGraphicsGrid map, Matrix4f pv, Matrix4f base, Construction site, float progress) {
		float top = site.scaffoldHeight(progress);
		if (top < .12f) return;
		LoadedTypeModel timber = woodMesh(EMaterialType.PLANK);
		for (int i = 0; i < 4; i++) {
			Matrix4f side = site.side(base, i);
			float span = (i & 1) == 0 ? site.width : site.depth;
			int bays = (int) Math.ceil(span / 3f);
			float step = span / bays;
			for (int j = 0; j < bays; j++) {
				Matrix4f post = new Matrix4f(side).translate(j * step, 0, 0);
				float row = post.m32() / WorldGrid.ROW;
				float foot = Math.min(0, WorldGrid.height(map, post.m30() + row * .5f, row) - base.m31()) - .08f;
				drawMesh(pv, post.translate(0, (top + foot) / 2, 0).rotateZ((float) Math.PI / 2)
						.scale(top - foot, .13f, .13f), timber);
			}
			for (float h = 1.35f; h <= top; h += 1.35f) {
				drawMesh(pv, new Matrix4f(side).translate(span / 2, h - .06f, 0).scale(span + .18f, .12f, .26f), timber);
				int level = Math.round(h / 1.35f);
				int bay = (level + i) % bays;
				float angle = (float) Math.atan2(1.23f, step);
				drawMesh(pv, new Matrix4f(side).translate((bay + .5f) * step, h - .675f, .075f)
						.rotateZ((level & 1) == 0 ? angle : -angle)
						.scale((float) Math.hypot(step, 1.23f), .095f, .085f), timber);
			}
		}
	}

	private void drawSiteSprites(IGraphicsGrid map, Matrix4f pv, IBuilding b, int x, int y, float yaw, float progress) {
		ImageLink[] frame = b.getBuildingVariant().getBuildImages();
		float ground = WorldGrid.height(map, x, y);
		float wx = WorldGrid.x(x, y), wz = WorldGrid.z(y);
		Matrix4f base = new Matrix4f().translation(wx, ground - .08f, wz).rotateY(yaw);
		shadow(pv, wx, ground, wz, 1.8f, .55f);
		// Stockyard pieces sit on separate tiles, not above the first sprite.
		if (b.getBuildingVariant().getType() == EBuildingType.STOCK) {
			for (ImageLink link : b.getBuildingVariant().getImages()) {
				LiveSettlerTextureCache.Entry e = liveSettlers.get(ImageProvider.getInstance().getImage(link));
				if (e == null) continue;
				float dx = (e.left + e.width * .5f) / WorldGrid.PIXELS;
				float dz = (e.top + e.height) / (WorldGrid.PIXELS * (float) Math.sin(WorldGrid.PITCH));
				float row = y + dz / WorldGrid.ROW;
				float floor = WorldGrid.height(map, x + dx + (row - y) * .5f, row) - .08f;
				float h = e.height * activeBillboardBoost / WorldGrid.PIXELS;
				Matrix4f model = new Matrix4f().translation(wx + dx, floor, wz + dz).rotateY(yaw).scale(e.width / WorldGrid.PIXELS, h, 1);
				glUniform2f(uBuildClip, 1, floor + progress * h);
				drawLiveSettler(e, Color.WHITE, new Matrix4f(pv).mul(model), model);
			}
			glUniform2f(uBuildClip, 0, 0);
			return;
		}
		if (frame.length > 0) drawSiteLayer(pv, base, frame, Math.min(1, progress * 2));
		float finish = frame.length == 0 ? progress : progress * 2 - 1;
		if (finish > 0) drawSiteLayer(pv, base.translate(0, 0, .02f), b.getBuildingVariant().getImages(), finish);
		glUniform2f(uBuildClip, 0, 0);
	}

	private void drawSiteLayer(Matrix4f pv, Matrix4f base, ImageLink[] links, float fraction) {
		LiveSettlerTextureCache.Entry main = null;
		for (int i = 0; i < links.length; i++) {
			LiveSettlerTextureCache.Entry e = liveSettlers.get(ImageProvider.getInstance().getImage(links[i]));
			if (e == null) continue;
			if (main == null) {
				main = e;
				glUniform2f(uBuildClip, 1, base.m31() + fraction * main.height * activeBillboardBoost / WorldGrid.PIXELS);
			}
			float bottom = main.top + main.height - e.top - e.height;
			Matrix4f model = new Matrix4f(base).scale(1 / WorldGrid.PIXELS, activeBillboardBoost / WorldGrid.PIXELS, 1)
					.translate(e.left + e.width * .5f, bottom, i * .002f).scale(e.width, e.height, 1);
			drawLiveSettler(e, Color.WHITE, new Matrix4f(pv).mul(model), model);
		}
	}

	private void drawBuildingOccupiers(Matrix4f pv, IBuilding.IOccupied building, BuildingOccupiers occupiers,
			float wx, float ground, float wz, float billboardYaw) {
		try {
			for (IBuildingOccupier occupier : building.getOccupiers()) {
				OccupierPlace place = occupier.getPlace();
				BuildingOccupiers.Slot slot = occupiers.slot(place);
				IGraphicsMovable movable = occupier.getMovable();
				if (slot == null || movable == null || movable.getPlayer() == null) continue;
				float ox = wx + slot.x, oy = ground + slot.y, oz = wz + slot.z;
				ECivilisation civ = movable.getPlayer().getCivilisation();
				EDirection frame;
				if (place.getSoldierClass() == ESoldierClass.INFANTRY) {
					// Keep window guards facing outward so their face is always visible through the arch.
					frame = place.looksRight() ? EDirection.SOUTH_EAST : EDirection.SOUTH_WEST;
				} else {
					float tileRow = oz / WorldGrid.ROW;
					float tileCol = ox + 0.5f * tileRow;
					frame = WorldGrid.frame(movable.getDirection(), activeEyeCol - tileCol, activeEyeRow - tileRow);
				}
				EMovableAction action = place.getSoldierClass() == ESoldierClass.INFANTRY
						? EMovableAction.NO_ACTION : movable.getAction();
				float progress = place.getSoldierClass() == ESoldierClass.INFANTRY ? 0f : movable.getMoveProgress();
				Image image = SettlerImageMap.getInstance().getImageForSettler(civ, movable.getMovableType(),
						action, EMaterialType.NO_MATERIAL, frame, progress);
				LiveSettlerTextureCache.Entry entry = liveSettlers.get(image);
				if (entry == null) continue;
				float baseH = entry.height / WorldGrid.PIXELS;
				float w = baseH * entry.width / entry.height;
				float h = baseH * activeBillboardBoost;
				float anchorShiftX = place.getSoldierClass() == ESoldierClass.INFANTRY
						? (entry.left + entry.width * 0.5f) / WorldGrid.PIXELS : 0f;
				Color color = MapDrawContext.getPlayerColor(movable.getPlayer().getPlayerId());
				Matrix4f transform = new Matrix4f().translate(ox, oy, oz).rotateY(billboardYaw)
						.translate(anchorShiftX, 0, 0).scale(w, h, 1);
				drawLiveSettler(entry, color, new Matrix4f(pv).mul(transform), transform);
			}
		} catch (java.util.ConcurrentModificationException ignored) {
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
	private void updateHeldMovement(IGraphicsGrid map, boolean mayorPov, float dt) {
		String k = heldKey;
		walkAmount = Math.max(0, walkAmount - 6 * dt);
		if (k == null || dt <= 0) return;
		float oldX = camX, oldY = camY;
		float speed = Float.parseFloat(System.getProperty("jsettlers.fp.moveSpeed", "3.2")); // tiles/second
		float step = speed * dt;
		float fx = (float) Math.cos(yaw), fz = (float) Math.sin(yaw);
		float rx = -fz, rz = fx;
		float dx = 0, dz = 0;
		if (k.equals("w") || k.equals("arrowup") || k.equals("up")) { dx += fx * step; dz += fz * step; }
		else if (k.equals("s") || k.equals("arrowdown") || k.equals("down")) { dx -= fx * step; dz -= fz * step; }
		else if (k.equals("a") || k.equals("arrowleft") || k.equals("left")) { dx -= rx * step; dz -= rz * step; if (k.startsWith("arrow")) yaw -= 1.8f * dt; }
		else if (k.equals("d") || k.equals("arrowright") || k.equals("right")) { dx += rx * step; dz += rz * step; if (k.startsWith("arrow")) yaw += 1.8f * dt; }
		float rowDelta = dz / WorldGrid.ROW;
		camX += dx + 0.5f * rowDelta;
		camY += rowDelta;
		camX = Math.max(0.5f, Math.min(mapWidth - 0.5f, camX));
		camY = Math.max(0.5f, Math.min(mapHeight - 0.5f, camY));
		if (mayorPov) {
			float fraction = MayorGround.walkFraction(map, oldX - .5f, oldY - .5f, camX - oldX, camY - oldY);
			camX = oldX + (camX - oldX) * fraction;
			camY = oldY + (camY - oldY) * fraction;
		}
		float distance = WorldGrid.distance(camX - oldX, camY - oldY);
		if (distance > 0) {
			walked = true;
			walkPhase = (walkPhase + distance * 3.5f) % (float) (2 * Math.PI);
			walkAmount = Math.min(1, walkAmount + 12 * dt);
		}
		// Phase 4 + targeted mayor: WASD walks the mayor through the village (camera follows as his POV).
		if (mayorPov) {
			FirstPersonRendererProvider.setMayorPosition(camX, camY);
		}
	}

	@Override
	public void onMouseMoved(float x, float y) {
		if (lastMouseX >= 0 && !transition.isActive() && (chat == null || !chat.typing())) {
			float dx = x - lastMouseX, dy = y - lastMouseY;
			yaw += dx * 0.0032f;
			pitch += dy * 0.0032f;
			pitch = Math.max(-1.2f, Math.min(1.2f, pitch));
		}
		lastMouseX = x; lastMouseY = y;
	}
}
