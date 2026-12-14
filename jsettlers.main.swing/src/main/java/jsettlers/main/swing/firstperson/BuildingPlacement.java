package jsettlers.main.swing.firstperson;

import org.joml.Matrix4f;

import jsettlers.common.buildings.IBuilding;
import jsettlers.graphics.image.Image;
import jsettlers.graphics.image.SingleImage;
import jsettlers.graphics.map.draw.ImageProvider;

/** Fit a mesh once per building type to the original sprite seen from the map camera. */
final class BuildingPlacement {
	static final float YAW = (float) Math.toRadians(35);
	final float scale, dx, dz, floor;

	static BuildingPlacement fit(GlbLoader.Model model, IBuilding building) {
		// The stockyard consists of six independent sprites, so retain its full blocked footprint.
		if (building.getBuildingVariant().getType() == jsettlers.common.buildings.EBuildingType.STOCK
				|| building.getBuildingVariant().getImages().length == 0) return null;
		Image image = ImageProvider.getInstance().getImage(building.getBuildingVariant().getImages()[0]);
		if (!(image instanceof SingleImage) || image.getWidth() == 0 || image.getHeight() == 0) return null;
		SingleImage sprite = (SingleImage) image;
		return new BuildingPlacement(model, sprite.getWidth(), sprite.getHeight(), sprite.getOffsetX(), sprite.getOffsetY());
	}

	BuildingPlacement(GlbLoader.Model model, int width, int height, int left, int top) {
		float cos = (float) Math.cos(YAW), sin = (float) Math.sin(YAW);
		float tilt = (float) Math.sin(WorldGrid.PITCH), rise = (float) Math.cos(WorldGrid.PITCH);
		float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
		float bottom = Float.POSITIVE_INFINITY, peak = Float.NEGATIVE_INFINITY;
		float[] p = model.positions;
		floor = model.bboxMin[1];
		for (int i = 0; i < p.length; i += 3) {
			float x = cos * p[i] + sin * p[i + 2];
			float z = cos * p[i + 2] - sin * p[i];
			float y = rise * (p[i + 1] - floor) - tilt * z;
			minX = Math.min(x, minX);
			maxX = Math.max(x, maxX);
			bottom = Math.min(bottom, y);
			peak = Math.max(peak, y);
		}
		// Preserve proportions and the projected area. Keep the centre and front
		// edge anchored even when the sprite and the mesh have different aspects.
		float area = Math.max(0.0001f, (maxX - minX) * (peak - bottom));
		scale = (float) Math.sqrt((float) width * height / area) / WorldGrid.PIXELS;
		dx = (left + width * 0.5f) / WorldGrid.PIXELS - (minX + maxX) * 0.5f * scale;
		dz = (bottom * scale + (top + height) / WorldGrid.PIXELS) / tilt;
	}

	Matrix4f apply(Matrix4f transform, float yaw) {
		return transform.translate(dx, 0, dz).rotateY(yaw).scale(scale).translate(0, -floor, 0);
	}
}
