package jsettlers.main.swing.firstperson;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.Test;

import jsettlers.graphics.map.draw.MapObjectDrawer;

import static org.junit.Assert.*;

public class FallingTreeTest {
	@Test
	public void fellingAndCuttingEndAtTheStumpWithoutShowingSaplings() {
		float[] progress = {0, .0011f, .0021f, .004f, .03f, .06f, .09f, .1f, .35f, .6f, .8f};
		for (int i = 0; i < progress.length; i++) {
			assertEquals(i, MapObjectDrawer.fallingTreeFrame(progress[i]));
		}
		assertEquals(10, MapObjectDrawer.fallingTreeFrame(1f));
	}

	@Test
	public void changingSpriteWidthsAndCameraAnglesKeepTheStumpFixed() {
		for (float yaw : new float[]{0, 1.2f, 3.14f}) {
			Matrix4f ground = new Matrix4f().translation(12, 4, 9).rotateY(yaw);
			for (int frame : new int[]{0, 3, 5, 10}) {
				int left = frame == 0 ? -21 : -8;
				int width = frame == 10 ? 17 : 91;
				LiveSettlerTextureCache.Entry e = new LiveSettlerTextureCache.Entry(0, width, 65, left, -60);
				Matrix4f model = GroundItem.fallingTree(ground, e, frame, 1);
				Vector3f root = model.transformPosition(new Vector3f(-left / (float) width - .5f, 0, 0));
				assertEquals(0f, root.distance(12, 4, 9), .0001f);
				if (frame == 3) assertTrue(model.m11() < 1.5f);
			}
		}
	}
}
