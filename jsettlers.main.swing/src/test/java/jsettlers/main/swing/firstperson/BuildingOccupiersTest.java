package jsettlers.main.swing.firstperson;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Test;

import jsettlers.common.buildings.BuildingVariant;
import jsettlers.common.buildings.EBuildingType;
import jsettlers.common.buildings.OccupierPlace;
import jsettlers.common.movable.ESoldierClass;
import jsettlers.common.player.ECivilisation;

import static org.junit.Assert.*;

public class BuildingOccupiersTest {

	@Test
	public void romanTowerPlacesInfantryInWindowCutoutAndBowmenOnRoofDeck() throws Exception {
		Path glb = Path.of("..", "sprite3d-pipeline/output/roman/graphics-glb/roman_building_tower.glb");
		if (!Files.exists(glb)) glb = Path.of("sprite3d-pipeline/output/roman/graphics-glb/roman_building_tower.glb");
		if (!Files.exists(glb)) return;

		GlbLoader.Model model = GlbLoader.load(glb);
		BuildingPlacement placement = new BuildingPlacement(model, 77, 117, -31, -93);
		BuildingVariant variant = EBuildingType.TOWER.getVariant(ECivilisation.ROMAN);
		BuildingOccupiers occupiers = BuildingOccupiers.fit(model, placement, variant.getOccupierPlaces(), null, null);
		assertNotNull(occupiers);

		BuildingOccupiers.Slot bow1 = null, bow2 = null, inf = null;
		for (OccupierPlace p : variant.getOccupierPlaces()) {
			BuildingOccupiers.Slot s = occupiers.slot(p);
			assertNotNull(s);
			if (p.getSoldierClass() == ESoldierClass.INFANTRY) {
				inf = s;
			} else if (bow1 == null) {
				bow1 = s;
			} else {
				bow2 = s;
			}
		}
		assertNotNull(inf);
		assertNotNull(bow1);
		assertNotNull(bow2);
		assertTrue("Tower window should be detected as a 3D cutout", inf.cutout);
		assertTrue("Infantry should stand on interior floor at window height", inf.y > 0.0f && inf.y < 2.2f);
		assertTrue("Infantry should stand inside the tower cutout, not outside", inf.z > -0.5f && inf.z < 1.1f);
		// Both bowmen stand on the same flat roof deck behind the crenellations (~5.59).
		assertEquals(bow1.y, bow2.y, 0.25f);
		assertTrue("Bowmen should stand on roof deck", bow1.y > 5.0f && bow1.y < 6.1f);
		assertTrue("Bowmen should be separated horizontally", Math.abs(bow2.x - bow1.x) > 0.8f);
	}

	@Test
	public void romanBigTowerLowerBowmenShareSameRoofLevel() throws Exception {
		Path glb = Path.of("..", "sprite3d-pipeline/output/roman/graphics-glb/roman_building_big_tower.glb");
		if (!Files.exists(glb)) glb = Path.of("sprite3d-pipeline/output/roman/graphics-glb/roman_building_big_tower.glb");
		if (!Files.exists(glb)) return;

		GlbLoader.Model model = GlbLoader.load(glb);
		BuildingPlacement placement = new BuildingPlacement(model, 116, 158, -56, -118);
		BuildingVariant variant = EBuildingType.BIG_TOWER.getVariant(ECivilisation.ROMAN);
		BuildingOccupiers occupiers = BuildingOccupiers.fit(model, placement, variant.getOccupierPlaces(), null, null);
		assertNotNull(occupiers);

		BuildingOccupiers.Slot leftBow = null, rightBow = null, topBow = null;
		for (OccupierPlace p : variant.getOccupierPlaces()) {
			BuildingOccupiers.Slot s = occupiers.slot(p);
			assertNotNull(s);
			if (p.getSoldierClass() == ESoldierClass.BOWMAN) {
				if (p.getOffsetX() < -10) leftBow = s;
				else if (p.getOffsetX() > 10) rightBow = s;
				else topBow = s;
			}
		}
		assertNotNull(leftBow);
		assertNotNull(rightBow);
		assertNotNull(topBow);
		assertEquals("Both lower roof bowmen stand at same roof height", leftBow.y, rightBow.y, 0.25f);
		assertTrue("Lower bowmen stand on lower roof deck (~3.4)", leftBow.y > 3.0f && leftBow.y < 4.0f);
		assertTrue("Top bowman stands high on upper tower (~7.0)", topBow.y > 6.5f && topBow.y < 7.8f);
	}
}
