package jsettlers.main.swing.firstperson;

import org.joml.Matrix4f;
import org.junit.Test;

import static org.junit.Assert.*;

public class ConstructionTest {
	private static Construction site() {
		GlbLoader.Model model = new GlbLoader.Model();
		model.bboxMin = new float[]{-2, -1, 0};
		model.bboxMax = new float[]{1, 3, 5};
		return new Construction(model, 2);
	}

	@Test
	public void constructionRisesFromFloorAndFrameComesDownBeforeHandover() {
		Construction site = site();
		assertEquals(0, site.builtHeight(0), .001f);
		assertEquals(4, site.builtHeight(.495f), .001f);
		assertEquals(8, site.builtHeight(.99f), .001f);
		assertTrue(site.scaffoldHeight(.3f) > site.builtHeight(.3f));
		assertTrue(site.scaffoldHeight(.95f) < site.scaffoldHeight(.8f));
		assertEquals(0, site.scaffoldHeight(.99f), .001f);
	}

	@Test
	public void scaffoldClosesAtAllFourCornersOnRotatedRectangularFootprints() {
		Construction site = site();
		Matrix4f base = new Matrix4f().translation(14, 3, 9).rotateY(.7f);
		for (int i = 0; i < 4; i++) {
			Matrix4f end = site.side(base, i).translate((i & 1) == 0 ? site.width : site.depth, 0, 0);
			Matrix4f next = site.side(base, (i + 1) % 4);
			assertEquals(next.m30(), end.m30(), .001f);
			assertEquals(3f, end.m31(), .001f);
			assertEquals(next.m32(), end.m32(), .001f);
		}
	}
}
