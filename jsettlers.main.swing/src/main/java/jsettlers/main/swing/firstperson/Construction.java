package jsettlers.main.swing.firstperson;

import org.joml.Matrix4f;

/** Dimensions in world tiles, measured from the finished model's floor. */
final class Construction {
	final float centerX, centerZ, width, depth, height;

	Construction(GlbLoader.Model model, float scale) {
		float[] min = model.bboxMin, max = model.bboxMax;
		centerX = (min[0] + max[0]) * .5f * scale;
		centerZ = (min[2] + max[2]) * .5f * scale;
		width = (max[0] - min[0]) * scale + .28f;
		depth = (max[2] - min[2]) * scale + .28f;
		height = (max[1] - min[1]) * scale;
	}

	float builtHeight(float progress) {
		return height * Math.min(1f, progress / .99f);
	}

	float scaffoldHeight(float progress) {
		// Put up the frame ahead of the walls, then dismantle it from the top.
		return Math.min(height * .85f, Math.min(builtHeight(progress) + .75f,
				height * Math.max(0, .99f - progress) / .2f));
	}

	/** Each side starts on one corner and runs along its local X axis. */
	Matrix4f side(Matrix4f base, int i) {
		float span = (i & 1) == 0 ? width : depth;
		float across = (i & 1) == 0 ? depth : width;
		return new Matrix4f(base).translate(centerX, 0, centerZ)
				.rotateY(i * (float) Math.PI / 2).translate(-span / 2, 0, across / 2);
	}
}
