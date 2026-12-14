package jsettlers.main.swing.firstperson;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import jsettlers.common.map.IGraphicsGrid;
import jsettlers.graphics.map.MapDrawContext;

/**
 * Smooth, reversible camera flight between the orthographic 2D/bird map view and the
 * 3D first-person POV. At progress {@code 0}, the 3D camera matches the exact map viewport
 * framing; at progress {@code 1}, it arrives at the target eye pose.
 */
final class PovTransition {
	static final float MAP_YAW = (float) (-Math.PI / 2.0);
	static final float MAP_PITCH = -WorldGrid.PITCH;
	static final float MAP_FOV_DEG = 2.0f;
	static final float POV_FOV_DEG = 68.0f;
	static final float SIDEBAR_END = 0.45f;
	private static final float DEFAULT_DURATION = 0.85f;

	/** Evaluated camera state for a single frame. */
	static final class Pose {
		final Vector3f eye = new Vector3f();
		final Vector3f anchor = new Vector3f();
		final Vector3f dir = new Vector3f();
		final Matrix4f proj = new Matrix4f();
		final Matrix4f view = new Matrix4f();
		final Matrix4f pv = new Matrix4f();
		float yaw, pitch, fovDeg, distance, visibleHeight;
		float progress, haze, shadowScale, billboardBoost;
	}

	private float progress = 1f;
	private float target = 1f;
	private boolean active = false;
	private boolean exitFinished = false;
	private boolean hasMapFrame = false;

	private final Vector3f mapAnchor = new Vector3f();
	private float mapVisibleHeight = 15f;

	float progress() {
		return progress;
	}

	boolean isActive() {
		return active;
	}

	boolean isExiting() {
		return active && target <= 0f;
	}

	boolean consumeExitFinished() {
		if (!exitFinished) return false;
		exitFinished = false;
		return true;
	}

	/** Snap directly to settled POV (e.g. direct autostart in FP mode). */
	void snapToPov() {
		progress = 1f;
		target = 1f;
		active = false;
		exitFinished = false;
	}

	/** Start flying from the current 2D map viewport down into POV. */
	void startEntry(IGraphicsGrid map, MapDrawContext context, int width, int height) {
		float duration = durationSeconds();
		if (duration <= 0f || context == null || width <= 0 || height <= 0) {
			snapToPov();
			return;
		}
		captureMapFrame(map, context, width, height);
		progress = 0f;
		target = 1f;
		active = true;
		exitFinished = false;
	}

	/** Start flying from POV back up to the current 2D map viewport, or reverse mid-entry. */
	boolean startExit(IGraphicsGrid map, MapDrawContext context, int width, int height, boolean refreshMapFrame) {
		float duration = durationSeconds();
		if (duration <= 0f || context == null || width <= 0 || height <= 0) {
			snapToPov();
			return false;
		}
		if (refreshMapFrame || !hasMapFrame) {
			captureMapFrame(map, context, width, height);
		}
		target = 0f;
		active = true;
		exitFinished = false;
		return true;
	}

	/** If currently flying out toward the map, smoothly reverse back into POV. */
	boolean resumeEntry() {
		if (!active || target > 0.5f) return false;
		target = 1f;
		exitFinished = false;
		return true;
	}

	/** Advance transition progress by delta time {@code dt} seconds. */
	void advance(float dt) {
		if (!active) return;
		float duration = durationSeconds();
		if (duration <= 0f) {
			progress = target;
			finishIfDone();
			return;
		}
		if (dt <= 0f) return;
		float step = dt / duration;
		if (target > progress) {
			progress = Math.min(target, progress + step);
		} else {
			progress = Math.max(target, progress - step);
		}
		finishIfDone();
	}

	private void finishIfDone() {
		if (target >= 1f && progress >= 1f) {
			progress = 1f;
			active = false;
		} else if (target <= 0f && progress <= 0f) {
			progress = 0f;
			active = false;
			exitFinished = true;
		}
	}

	void captureMapFrame(IGraphicsGrid map, MapDrawContext context, int width, int height) {
		float zoom = Math.max(0.05f, context.getScreen().getZoom());
		int offsetX = (int) (-context.getScreen().getLeft() + 0.5f);
		int offsetY = (int) (-context.getScreen().getBottom() + 0.5f);
		float centerViewX = width / (2f * zoom) - offsetX;
		float centerViewY = height / (2f * zoom) - offsetY;
		setMapFrame(map, centerViewX, centerViewY, height / (WorldGrid.PIXELS * zoom));
	}

	void setMapFrame(IGraphicsGrid map, float centerViewX, float centerViewY, float visibleHeight) {
		int mapHeight = map.getHeight();
		float gx = (centerViewX - 0.5f * (mapHeight - 1) * WorldGrid.PIXELS) / WorldGrid.PIXELS;
		float uCenter = (centerViewY - (mapHeight - 1) * (WorldGrid.PIXELS * WorldGrid.ROW * (float) Math.sin(WorldGrid.PITCH))) / WorldGrid.PIXELS;
		float sinPitch = (float) Math.sin(WorldGrid.PITCH);
		float cosPitch = (float) Math.cos(WorldGrid.PITCH);
		float gy = 0f;
		float gz = -uCenter / sinPitch;
		for (int i = 0; i < 4; i++) {
			float row = gz / WorldGrid.ROW;
			float col = gx + 0.5f * row;
			gy = WorldGrid.height(map, col, row);
			gz = (gy * cosPitch - uCenter) / sinPitch;
		}
		mapAnchor.set(gx, gy, gz);
		mapVisibleHeight = Math.max(1f, visibleHeight);
		hasMapFrame = true;
	}

	/** Evaluate the camera pose for the current progress given the target POV eye and orientation. */
	Pose evaluate(IGraphicsGrid map, Vector3f povEye, float povYaw, float povPitch, int width, int height, Pose out) {
		float t = active ? clamp01(progress) : 1f;
		float s = smoothstep(t);
		float aspect = width / (float) Math.max(1, height);

		out.progress = t;
		if (t >= 1f || !hasMapFrame) {
			out.anchor.set(povEye);
			out.eye.set(povEye);
			out.yaw = povYaw;
			out.pitch = povPitch;
			out.fovDeg = POV_FOV_DEG;
			out.distance = 0f;
			out.visibleHeight = 0f;
			out.haze = 1f;
			out.shadowScale = 1f;
			out.billboardBoost = 1f;
			buildMatrices(out, aspect, 0.07f, 100f);
			return out;
		}

		// Keep north locked for the first 12% so breaking away from the 2D map feels grounded.
		float yawWeight = smoothstep(clamp01((t - 0.12f) / 0.88f));
		float yaw = MAP_YAW + shortestAngleDelta(MAP_YAW, povYaw) * yawWeight;
		float pitch = lerp(MAP_PITCH, povPitch, s);
		float fovDeg = lerp(MAP_FOV_DEG, POV_FOV_DEG, (float) Math.pow(s, 0.85));
		float visibleHeight = mapVisibleHeight * (float) Math.pow(1f - s, 1.35);
		float halfTan = (float) Math.tan(Math.toRadians(fovDeg * 0.5));
		float distance = visibleHeight / (2f * halfTan);

		out.anchor.set(
				lerp(mapAnchor.x, povEye.x, s),
				lerp(mapAnchor.y, povEye.y, s),
				lerp(mapAnchor.z, povEye.z, s));
		out.yaw = yaw;
		out.pitch = pitch;
		out.fovDeg = fovDeg;
		out.distance = distance;
		out.visibleHeight = visibleHeight;
		out.dir.set(
				(float) (Math.cos(yaw) * Math.cos(pitch)),
				(float) Math.sin(pitch),
				(float) (Math.sin(yaw) * Math.cos(pitch)));
		out.eye.set(out.anchor).fma(-distance, out.dir);

		// Keep the sweeping camera safely above hillsides during the final approach.
		if (map != null && s > 0.35f) {
			float eyeRow = out.eye.z / WorldGrid.ROW;
			float eyeCol = out.eye.x + 0.5f * eyeRow;
			float floor = WorldGrid.height(map, eyeCol, eyeRow) + 0.55f;
			if (out.eye.y < floor) {
				out.eye.y = floor;
			}
		}

		out.haze = smoothstep(clamp01((s - 0.12f) / 0.65f));
		out.shadowScale = lerp(0.25f, 1f, smoothstep(clamp01(t / 0.35f)));
		out.billboardBoost = lerp(1f / (float) Math.cos(WorldGrid.PITCH), 1f, s);

		float sceneSpan = Math.max(80f, visibleHeight * 2.2f);
		float near = Math.max(0.07f, distance - sceneSpan);
		float far = Math.max(100f, distance + sceneSpan);
		buildMatrices(out, aspect, near, far);
		return out;
	}

	private static void buildMatrices(Pose out, float aspect, float near, float far) {
		out.dir.set(
				(float) (Math.cos(out.yaw) * Math.cos(out.pitch)),
				(float) Math.sin(out.pitch),
				(float) (Math.sin(out.yaw) * Math.cos(out.pitch)));
		out.proj.setPerspective((float) Math.toRadians(out.fovDeg), aspect, near, far);
		out.view.setLookAt(out.eye, new Vector3f(out.eye).add(out.dir), new Vector3f(0, 1, 0));
		out.pv.set(out.proj).mul(out.view);
	}

	static float sidebarSlide(float progress) {
		return smoothstep(clamp01(progress / SIDEBAR_END));
	}

	static float shortestAngleDelta(float from, float to) {
		double diff = (to - from) % (2.0 * Math.PI);
		if (diff > Math.PI) diff -= 2.0 * Math.PI;
		if (diff < -Math.PI) diff += 2.0 * Math.PI;
		return (float) diff;
	}

	static float smoothstep(float x) {
		float c = clamp01(x);
		return c * c * (3f - 2f * c);
	}

	static float clamp01(float x) {
		return Math.max(0f, Math.min(1f, x));
	}

	private static float lerp(float a, float b, float t) {
		return a + (b - a) * t;
	}

	static float durationSeconds() {
		String raw = System.getProperty("jsettlers.fp.transitionSeconds");
		if (raw == null || raw.isEmpty()) return DEFAULT_DURATION;
		try {
			return Math.max(0f, Float.parseFloat(raw));
		} catch (NumberFormatException ignored) {
			return DEFAULT_DURATION;
		}
	}
}
