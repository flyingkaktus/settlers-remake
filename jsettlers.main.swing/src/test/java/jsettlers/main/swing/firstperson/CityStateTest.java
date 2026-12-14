package jsettlers.main.swing.firstperson;

import org.junit.Test;

import static org.junit.Assert.*;

public class CityStateTest {
	@Test
	public void buildsPeacefulCityBackgroundFromSettlementState() {
		CityState state = new CityState();
		CityState.Context ctx = state.update(1000, new CityState.Snapshot(
				40, 39, 1, 0, 0, 0, 6, 3, 0, 2, 0, 2, 0));
		assertEquals(CityState.WarPhase.PEACE, ctx.warPhase);
		assertFalse(ctx.underAttack());
		assertTrue(ctx.background.contains("Frieden"));
		assertTrue(ctx.background.contains("fleißig gebaut"));
		assertTrue(ctx.background.contains("Schlafplätze sind knapp"));
		assertTrue(ctx.background.contains("kaum von Soldaten bewacht"));
	}

	@Test
	public void detectsAttackFromMessageOrEnemiesAndTransitionsThroughAftermath() {
		CityState state = new CityState();
		// Baseline peaceful sample
		state.update(1000, new CityState.Snapshot(
				60, 40, 10, 0, 0, 0, 15, 0, 2, 3, 2, 10, 0));

		// Attack event arrives with enemy in territory and casualties + lost building
		CityState.Context underAttack = state.update(5000, new CityState.Snapshot(
				60, 38, 8, 2, 1, 3, 14, 0, 2, 3, 2, 10, 1));
		assertEquals(CityState.WarPhase.UNDER_ATTACK, underAttack.warPhase);
		assertTrue(underAttack.underAttack());
		assertEquals(CityNews.Topic.ATTACK, underAttack.topic);
		assertTrue(underAttack.background.contains("AKUTER ANGRIFF"));
		assertTrue(underAttack.background.contains("Feindliche Soldaten"));
		assertTrue(underAttack.background.contains("Männer verloren"));
		assertTrue(underAttack.background.contains("Gebäude"));
		assertTrue(underAttack.background.contains("Verwundete"));

		// After attack hold expires -> aftermath
		CityState.Context aftermath = state.update(5000 + CityState.ATTACK_HOLD_MS + 1000,
				new CityState.Snapshot(60, 38, 8, 0, 0, 0, 14, 0, 2, 3, 2, 10, 1));
		assertEquals(CityState.WarPhase.AFTERMATH, aftermath.warPhase);
		assertTrue(aftermath.aftermath());
		assertTrue(aftermath.background.contains("Nachwirkung"));

		// After aftermath expires -> back to peace
		CityState.Context peace = state.update(5000 + CityState.ATTACK_HOLD_MS + CityState.AFTERMATH_HOLD_MS + 1000,
				new CityState.Snapshot(60, 38, 8, 0, 0, 0, 14, 0, 2, 3, 2, 10, 1));
		assertEquals(CityState.WarPhase.PEACE, peace.warPhase);
		assertTrue(peace.background.contains("Frieden"));
		assertNull(peace.topic);
	}
}
