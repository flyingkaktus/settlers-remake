package jsettlers.main.swing.firstperson;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import jsettlers.common.buildings.BuildingVariant;
import jsettlers.common.buildings.OccupierPlace;
import jsettlers.common.movable.EMovableType;
import jsettlers.common.movable.ESoldierClass;
import jsettlers.common.player.ECivilisation;
import jsettlers.graphics.image.Image;
import jsettlers.graphics.image.SingleImage;
import jsettlers.graphics.map.draw.ECommonLinkType;
import jsettlers.graphics.map.draw.ImageLinkMap;
import jsettlers.graphics.map.draw.ImageProvider;

/**
 * Resolves 2D {@link OccupierPlace} pixel offsets into 3D building-local anchor positions
 * on the fitted GLB mesh (infantry inside/at windows, bowmen standing on roof decks).
 * Computed once per building type when the GLB model is loaded.
 */
final class BuildingOccupiers {
	private static final float COS_P = (float) Math.cos(WorldGrid.PITCH);
	private static final float SIN_P = (float) Math.sin(WorldGrid.PITCH);
	private static final float RAY_START = 20f;

	static final class Slot {
		final float x, y, z;
		final boolean cutout;

		Slot(float x, float y, float z, boolean cutout) {
			this.x = x;
			this.y = y;
			this.z = z;
			this.cutout = cutout;
		}
	}

	private final Map<OccupierPlace, Slot> slots;

	private BuildingOccupiers(Map<OccupierPlace, Slot> slots) {
		this.slots = slots;
	}

	Slot slot(OccupierPlace place) {
		return slots.get(place);
	}

	static BuildingOccupiers fit(GlbLoader.Model model, BuildingPlacement placement, BuildingVariant variant) {
		OccupierPlace[] places = variant == null ? null : variant.getOccupierPlaces();
		if (model == null || placement == null || places == null || places.length == 0) {
			return null;
		}
		ECivilisation civ = variant.getCivilisation();
		SingleImage garLeft = garrisonSprite(civ, false);
		SingleImage garRight = garrisonSprite(civ, true);
		return fit(model, placement, places, garLeft, garRight);
	}

	static BuildingOccupiers fit(GlbLoader.Model model, BuildingPlacement placement, OccupierPlace[] places,
			SingleImage garLeft, SingleImage garRight) {
		Matrix4f mat = placement.apply(new Matrix4f(), BuildingPlacement.YAW);
		int count = model.positions.length / 3;
		float[] verts = new float[count * 3];
		float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
		float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
		Vector3f tmp = new Vector3f();
		for (int i = 0; i < count; i++) {
			mat.transformPosition(model.positions[3 * i], model.positions[3 * i + 1], model.positions[3 * i + 2], tmp);
			verts[3 * i] = tmp.x;
			verts[3 * i + 1] = tmp.y;
			verts[3 * i + 2] = tmp.z;
			minX = Math.min(minX, tmp.x); maxX = Math.max(maxX, tmp.x);
			minZ = Math.min(minZ, tmp.z); maxZ = Math.max(maxZ, tmp.z);
		}
		float modelCenterX = (minX + maxX) * 0.5f;
		float modelCenterZ = (minZ + maxZ) * 0.5f;
		Map<OccupierPlace, Slot> map = new IdentityHashMap<>();
		for (OccupierPlace place : places) {
			if (place.getSoldierClass() == ESoldierClass.BOWMAN) {
				map.put(place, findRoof(place.getOffsetX(), place.getOffsetY(), verts, model.indices));
			} else {
				SingleImage sprite = place.looksRight() ? garRight : garLeft;
				float sw = sprite != null ? sprite.getWidth() : 18f;
				float sh = sprite != null ? sprite.getHeight() : 23f;
				float sx = sprite != null ? sprite.getOffsetX() : 0f;
				float sy = sprite != null ? sprite.getOffsetY() : 0f;
				float cx = place.getOffsetX() + sx + sw * 0.5f;
				float botY = place.getOffsetY() - (sy + sh);
				float midY = botY + sh * 0.5f;
				map.put(place, findWindow(cx, midY, sh / WorldGrid.PIXELS, modelCenterX, modelCenterZ, verts, model.indices));
			}
		}
		return new BuildingOccupiers(map);
	}

	private static SingleImage garrisonSprite(ECivilisation civ, boolean looksRight) {
		try {
			Image img = ImageProvider.getInstance().getImage(ImageLinkMap.get(
					civ, looksRight ? ECommonLinkType.GARRISON_RIGHT : ECommonLinkType.GARRISON_LEFT, EMovableType.SWORDSMAN_L1));
			return img instanceof SingleImage ? (SingleImage) img : null;
		} catch (Throwable ignored) {
			return null;
		}
	}

	static Slot findRoof(float px, float py, float[] verts, int[] indices) {
		// Look along the isometric view ray for the first true roof platform (skipping thin merlon teeth).
		for (int dy : new int[]{0, 4, -4, 8}) {
			for (int dx : new int[]{0, -4, 4}) {
				List<float[]> hits = cast(px + dx, py + dy, verts, indices);
				float[] roof = pickRoofHit(hits);
				if (roof != null) {
					float[] pos = pointOnRay(px, py, roof[0]);
					return new Slot(pos[0], roof[2], pos[2], false);
				}
			}
		}
		List<float[]> fallback = cast(px, py, verts, indices);
		if (!fallback.isEmpty()) {
			float[] h = fallback.get(0);
			return new Slot(h[1], h[2], h[3], false);
		}
		float[] p = pointOnRay(px, py, RAY_START);
		return new Slot(p[0], Math.max(0f, p[1]), p[2], false);
	}

	private static float[] pickRoofHit(List<float[]> hits) {
		float[] best = null;
		for (float[] h : hits) {
			if (h[5] <= 0.70f || h[2] < 1.5f) continue;
			if (best == null) {
				best = h;
			} else if (best[2] - h[2] > 0.15f && best[2] - h[2] < 1.4f) {
				// Step down from a front battlement/merlon top onto the real roof deck right behind it.
				best = h;
			}
		}
		return best;
	}

	static Slot findWindow(float cx, float midY, float spriteWorldHeight, float modelCenterX, float modelCenterZ,
			float[] verts, int[] indices) {
		List<float[]> centerHits = cast(cx, midY, verts, indices);
		float tCenter = centerHits.isEmpty() ? Float.POSITIVE_INFINITY : centerHits.get(0)[0];
		// Sample left/right window jambs and bottom sill (avoiding overhanging balconies/roofs above).
		float[][] frameOffsets = {{-7, 0}, {7, 0}, {0, -9}, {-6, -5}, {6, -5}};
		List<Float> frameTs = new ArrayList<>();
		for (float[] o : frameOffsets) {
			List<float[]> fh = cast(cx + o[0], midY + o[1], verts, indices);
			if (!fh.isEmpty()) frameTs.add(fh.get(0)[0]);
		}
		frameTs.sort(Float::compare);
		float tFrame = frameTs.isEmpty() ? Float.POSITIVE_INFINITY : frameTs.get(frameTs.size() / 2);
		boolean cutout = Float.isFinite(tFrame) && (tCenter > tFrame + 0.45f);
		if (cutout) {
			// Refine (cx, midY) to the geometric center of the carved window opening so the head is framed cleanly.
			float sumX = 0f, sumY = 0f;
			int holeCount = 0;
			for (int dy = -6; dy <= 6; dy += 3) {
				for (int dx = -6; dx <= 6; dx += 3) {
					List<float[]> h = cast(cx + dx, midY + dy, verts, indices);
					float th = h.isEmpty() ? Float.POSITIVE_INFINITY : h.get(0)[0];
					if (th > tFrame + 0.45f) {
						sumX += cx + dx;
						sumY += midY + dy;
						holeCount++;
					}
				}
			}
			if (holeCount > 0) {
				cx = sumX / holeCount;
				midY = sumY / holeCount;
			}
			// Step inward from the window opening toward the building's interior center so the guard
			// stands centered inside the hollow room without clipping any outer wall from side angles.
			float[] wall = pointOnRay(cx, midY, tFrame);
			float inX = modelCenterX - wall[0], inZ = modelCenterZ - wall[2];
			float len = (float) Math.hypot(inX, inZ);
			float step = Math.min(0.65f, len * 0.65f);
			float px = len > 0.01f ? wall[0] + inX / len * step : wall[0];
			float pz = len > 0.01f ? wall[2] + inZ / len * step : wall[2];
			float py = Math.max(0.05f, wall[1] - spriteWorldHeight * 0.72f);
			return new Slot(px, py, pz, true);
		}
		float tPlace = Float.isFinite(tCenter) ? tCenter - 0.30f : (Float.isFinite(tFrame) ? tFrame - 0.30f : RAY_START);
		float[] mid = pointOnRay(cx, midY, tPlace);
		return new Slot(mid[0], Math.max(0.05f, mid[1] - spriteWorldHeight * 0.52f), mid[2], false);
	}

	private static float[] pointOnRay(float px, float py, float t) {
		float ox = px / WorldGrid.PIXELS;
		float oy = py / WorldGrid.PIXELS;
		return new float[]{
			ox,
			oy * COS_P + (RAY_START - t) * SIN_P,
			-oy * SIN_P + (RAY_START - t) * COS_P
		};
	}

	private static List<float[]> cast(float px, float py, float[] verts, int[] indices) {
		float[] ro = pointOnRay(px, py, 0f);
		float[] rd = {0f, -SIN_P, -COS_P};
		List<float[]> hits = new ArrayList<>();
		for (int i = 0; i < indices.length; i += 3) {
			int i0 = indices[i] * 3, i1 = indices[i + 1] * 3, i2 = indices[i + 2] * 3;
			float[] r = rayTri(ro, rd, verts, i0, i1, i2);
			if (r != null) hits.add(r);
		}
		hits.sort(Comparator.comparingDouble(r -> r[0]));
		return hits;
	}

	private static float[] rayTri(float[] ro, float[] rd, float[] v, int i0, int i1, int i2) {
		float v0x = v[i0], v0y = v[i0 + 1], v0z = v[i0 + 2];
		float e1x = v[i1] - v0x, e1y = v[i1 + 1] - v0y, e1z = v[i1 + 2] - v0z;
		float e2x = v[i2] - v0x, e2y = v[i2 + 1] - v0y, e2z = v[i2 + 2] - v0z;
		float hx = rd[1] * e2z - rd[2] * e2y;
		float hy = rd[2] * e2x - rd[0] * e2z;
		float hz = rd[0] * e2y - rd[1] * e2x;
		float a = e1x * hx + e1y * hy + e1z * hz;
		if (Math.abs(a) < 1e-7f) return null;
		float f = 1f / a;
		float sx = ro[0] - v0x, sy = ro[1] - v0y, sz = ro[2] - v0z;
		float u = f * (sx * hx + sy * hy + sz * hz);
		if (u < 0f || u > 1f) return null;
		float qx = sy * e1z - sz * e1y;
		float qy = sz * e1x - sx * e1z;
		float qz = sx * e1y - sy * e1x;
		float tv = f * (rd[0] * qx + rd[1] * qy + rd[2] * qz);
		if (tv < 0f || u + tv > 1f) return null;
		float t = f * (e2x * qx + e2y * qy + e2z * qz);
		float nx = e1y * e2z - e1z * e2y;
		float ny = e1z * e2x - e1x * e2z;
		float nz = e1x * e2y - e1y * e2x;
		float nl = (float) Math.sqrt(nx * nx + ny * ny + nz * nz) + 1e-9f;
		return new float[]{t, ro[0] + t * rd[0], ro[1] + t * rd[1], ro[2] + t * rd[2], nx / nl, ny / nl, nz / nl};
	}
}
