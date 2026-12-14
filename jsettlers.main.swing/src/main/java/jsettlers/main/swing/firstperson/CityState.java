package jsettlers.main.swing.firstperson;

import java.util.EnumSet;
import java.util.Set;

import jsettlers.common.buildings.EBuildingType;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.movable.EMovableAction;
import jsettlers.common.movable.EMovableType;
import jsettlers.common.player.IInGamePlayer;
import jsettlers.common.player.IPlayer;
import jsettlers.common.position.ShortPoint2D;
import jsettlers.graphics.map.firstperson.FirstPersonRendererProvider;
import jsettlers.logic.buildings.Building;
import jsettlers.logic.movable.MovableManager;
import jsettlers.logic.movable.interfaces.ILogicMovable;

/**
 * Tracks a read-only overview of the local player's city state (peace vs. attack/war,
 * settlement size, construction, housing, food, economy, defense, and recent losses)
 * so AI-generated citizen conversations stay grounded in what is happening.
 */
final class CityState {
	static final int SAMPLE_INTERVAL_MS = 1500;
	static final int ATTACK_HOLD_MS = 35_000;
	static final int AFTERMATH_HOLD_MS = 300_000;
	static final int BUILDING_LOST_HOLD_MS = 45_000;

	private static final Set<EBuildingType> FOOD_BUILDINGS = EnumSet.of(
			EBuildingType.FARM, EBuildingType.PIG_FARM, EBuildingType.MILL,
			EBuildingType.SLAUGHTERHOUSE, EBuildingType.BAKER, EBuildingType.FISHER,
			EBuildingType.RICE_FARM);

	enum WarPhase {
		PEACE,
		UNDER_ATTACK,
		AFTERMATH
	}

	static final class Snapshot {
		final int beds;
		final int citizens;
		final int soldiers;
		final int fightingSoldiers;
		final int woundedSoldiers;
		final int enemiesInTerritory;
		final int finishedBuildings;
		final int constructingBuildings;
		final int militaryBuildings;
		final int foodBuildings;
		final int producedGold;
		final int producedSoldiers;
		final int attackEvents;

		Snapshot(int beds, int citizens, int soldiers, int fightingSoldiers, int woundedSoldiers,
				int enemiesInTerritory, int finishedBuildings, int constructingBuildings,
				int militaryBuildings, int foodBuildings, int producedGold, int producedSoldiers,
				int attackEvents) {
			this.beds = beds;
			this.citizens = citizens;
			this.soldiers = soldiers;
			this.fightingSoldiers = fightingSoldiers;
			this.woundedSoldiers = woundedSoldiers;
			this.enemiesInTerritory = enemiesInTerritory;
			this.finishedBuildings = finishedBuildings;
			this.constructingBuildings = constructingBuildings;
			this.militaryBuildings = militaryBuildings;
			this.foodBuildings = foodBuildings;
			this.producedGold = producedGold;
			this.producedSoldiers = producedSoldiers;
			this.attackEvents = attackEvents;
		}
	}

	static final class Context {
		static final Context EMPTY = new Context(WarPhase.PEACE, null, "");

		final WarPhase warPhase;
		final CityNews.Topic topic;
		final String background;

		Context(WarPhase warPhase, CityNews.Topic topic, String background) {
			this.warPhase = warPhase;
			this.topic = topic;
			this.background = background == null ? "" : background;
		}

		static Context of(CityNews.Topic topic) {
			WarPhase phase = topic == CityNews.Topic.ATTACK ? WarPhase.UNDER_ATTACK : WarPhase.PEACE;
			return new Context(phase, topic, topic == null ? "" : topic.fact);
		}

		boolean underAttack() {
			return warPhase == WarPhase.UNDER_ATTACK;
		}

		boolean aftermath() {
			return warPhase == WarPhase.AFTERMATH;
		}
	}

	private final CityNews news = new CityNews();
	private int lastSampleTime = Integer.MIN_VALUE;
	private int lastAttackEvents = -1;
	private int lastCombatTime = Integer.MIN_VALUE;
	private boolean hasHadCombat;
	private int prevSoldiers = -1;
	private int prevFinishedBuildings = -1;
	private int recentSoldierLosses;
	private int recentBuildingLosses;
	private int buildingLostUntil = Integer.MIN_VALUE;
	private Snapshot lastSnapshot;
	private Context current = Context.EMPTY;

	Context current() {
		return current;
	}

	Context update(int now, IInGamePlayer player, IGraphicsGrid map) {
		if (player == null) {
			current = Context.EMPTY;
			return current;
		}
		int attackEvents = FirstPersonRendererProvider.getAttackCount();
		boolean attackTriggered = lastAttackEvents >= 0 && attackEvents != lastAttackEvents;
		if (lastSampleTime == Integer.MIN_VALUE || now < lastSampleTime
				|| now - lastSampleTime >= SAMPLE_INTERVAL_MS || attackTriggered) {
			lastSampleTime = now;
			return update(now, sample(player, map, attackEvents));
		}
		// Refresh time-based expiry without re-scanning all entities every frame.
		return refreshTime(now);
	}

	private Context refreshTime(int now) {
		WarPhase phase = computeWarPhase(now);
		if (phase != current.warPhase || (current.topic == CityNews.Topic.BUILDING_LOST && now >= buildingLostUntil)) {
			if (phase == WarPhase.PEACE) {
				recentSoldierLosses = 0;
				if (now >= buildingLostUntil) recentBuildingLosses = 0;
			}
			CityNews.Topic effectiveTopic = phase == WarPhase.UNDER_ATTACK
					? CityNews.Topic.ATTACK
					: (now < buildingLostUntil ? CityNews.Topic.BUILDING_LOST : null);
			String bg = lastSnapshot != null ? buildBackground(lastSnapshot, phase) : current.background;
			current = new Context(phase, effectiveTopic, bg);
		}
		return current;
	}

	Context update(int now, Snapshot snap) {
		if (snap == null) {
			current = Context.EMPTY;
			return current;
		}
		lastSnapshot = snap;

		CityNews.Topic newsTopic = news.update(now, snap.beds, snap.producedGold, snap.producedSoldiers);

		boolean newAttackEvent = lastAttackEvents >= 0 && snap.attackEvents > lastAttackEvents;
		lastAttackEvents = snap.attackEvents;

		if (prevSoldiers >= 0 && snap.soldiers < prevSoldiers) {
			recentSoldierLosses += (prevSoldiers - snap.soldiers);
		}
		prevSoldiers = snap.soldiers;

		if (prevFinishedBuildings >= 0 && snap.finishedBuildings < prevFinishedBuildings) {
			recentBuildingLosses += (prevFinishedBuildings - snap.finishedBuildings);
			buildingLostUntil = now + BUILDING_LOST_HOLD_MS;
		}
		prevFinishedBuildings = snap.finishedBuildings;

		boolean activeCombatNow = newAttackEvent || snap.enemiesInTerritory > 0 || snap.fightingSoldiers > 0;
		if (activeCombatNow) {
			lastCombatTime = now;
			hasHadCombat = true;
		}

		WarPhase phase = computeWarPhase(now);
		if (phase == WarPhase.PEACE) {
			recentSoldierLosses = 0;
			if (now >= buildingLostUntil) {
				recentBuildingLosses = 0;
			}
		}

		CityNews.Topic effectiveTopic;
		if (phase == WarPhase.UNDER_ATTACK) {
			effectiveTopic = CityNews.Topic.ATTACK;
		} else if (now < buildingLostUntil) {
			effectiveTopic = CityNews.Topic.BUILDING_LOST;
		} else {
			effectiveTopic = newsTopic;
		}

		String background = buildBackground(snap, phase);
		current = new Context(phase, effectiveTopic, background);
		return current;
	}

	private WarPhase computeWarPhase(int now) {
		if (!hasHadCombat) return WarPhase.PEACE;
		int elapsed = now - lastCombatTime;
		if (elapsed < 0) return WarPhase.PEACE;
		if (elapsed < ATTACK_HOLD_MS) return WarPhase.UNDER_ATTACK;
		if (elapsed < ATTACK_HOLD_MS + AFTERMATH_HOLD_MS) return WarPhase.AFTERMATH;
		return WarPhase.PEACE;
	}

	private String buildBackground(Snapshot s, WarPhase phase) {
		StringBuilder sb = new StringBuilder();
		if (phase == WarPhase.UNDER_ATTACK) {
			sb.append("AKUTER ANGRIFF: Unsere Stadt wird gerade angegriffen!");
			if (s.enemiesInTerritory > 0) sb.append(" Feindliche Soldaten stehen auf unserem Gebiet.");
			else if (s.fightingSoldiers > 0) sb.append(" Unsere Soldaten stehen im Gefecht.");
			if (recentSoldierLosses > 0) sb.append(" Wir haben bereits Männer verloren.");
			if (recentBuildingLosses > 0) sb.append(" Gebäude gingen verloren oder wurden zerstört.");
			if (s.woundedSoldiers > 0) sb.append(" Es gibt Verwundete.");
			sb.append(' ');
		} else if (phase == WarPhase.AFTERMATH) {
			sb.append("Nachwirkung eines Angriffs: Vor Kurzem wurde die Stadt angegriffen; die Kämpfe sind vorerst abgeflaut, aber die Unruhe sitzt noch tief.");
			if (recentSoldierLosses > 0 || recentBuildingLosses > 0) {
				sb.append(" Der Angriff hat spürbare Verluste hinterlassen.");
			}
			sb.append(' ');
		} else {
			sb.append("In der Stadt herrscht Frieden. ");
		}

		if (s.finishedBuildings < 8 && s.beds < 35) {
			sb.append("Die Siedlung ist noch klein und im Aufbau.");
		} else if (s.finishedBuildings < 22) {
			sb.append("Die Stadt wächst stetig.");
		} else {
			sb.append("Es ist eine stattliche, belebte Stadt.");
		}

		if (s.constructingBuildings >= 3) {
			sb.append(" An mehreren Stellen wird fleißig gebaut.");
		} else if (s.constructingBuildings >= 1) {
			sb.append(" Es entstehen neue Gebäude.");
		}

		if (s.beds > 0 && s.citizens >= s.beds - 2) {
			sb.append(" Schlafplätze sind knapp.");
		}

		if (s.foodBuildings >= 3 && s.producedGold > 0) {
			sb.append(" Versorgung und Schatzkammer stehen gut.");
		} else if (s.foodBuildings >= 2) {
			sb.append(" Die Versorgung mit Nahrung läuft.");
		} else if (s.foodBuildings == 0 && s.finishedBuildings >= 5) {
			sb.append(" Es gibt noch kaum Nahrungsbetriebe.");
		}
		if (s.producedGold > 0 && s.foodBuildings < 3) {
			sb.append(" Es wurde bereits Gold geschmolzen.");
		}

		if (s.soldiers <= 2) {
			sb.append(" Die Stadt ist kaum von Soldaten bewacht.");
		} else if (s.soldiers >= 15) {
			sb.append(" Eine starke Garnison schützt die Stadt.");
		} else if (s.soldiers >= 6 || s.militaryBuildings >= 2) {
			sb.append(" Soldaten sichern die Grenzen.");
		}

		return sb.toString().trim();
	}

	private static Snapshot sample(IInGamePlayer player, IGraphicsGrid map, int attackEvents) {
		byte playerId = player.getPlayerId();
		byte teamId = player.getTeamId();
		int beds = player.getBedInformation() != null ? player.getBedInformation().getTotalBedAmount() : 0;
		int producedGold = player.getEndgameStatistic() != null ? player.getEndgameStatistic().getAmountOfProducedGold() : 0;
		int producedSoldiers = player.getEndgameStatistic() != null ? player.getEndgameStatistic().getAmountOfProducedSoldiers() : 0;

		int finishedBuildings = 0;
		int constructingBuildings = 0;
		int militaryBuildings = 0;
		int foodBuildings = 0;
		for (Building b : Building.getAllBuildings()) {
			if (b == null || b.isDestroyed()) continue;
			IPlayer owner = b.getPlayer();
			if (owner == null || owner.getPlayerId() != playerId) continue;
			if (b.isConstructionFinished()) {
				finishedBuildings++;
				EBuildingType type = b.getBuildingVariant().getType();
				if (type.isMilitaryBuilding() || type == EBuildingType.BARRACK) militaryBuildings++;
				if (FOOD_BUILDINGS.contains(type)) foodBuildings++;
			} else {
				constructingBuildings++;
			}
		}

		int citizens = 0;
		int soldiers = 0;
		int fightingSoldiers = 0;
		int woundedSoldiers = 0;
		int enemiesInTerritory = 0;
		int mapW = map != null ? map.getWidth() : 0;
		int mapH = map != null ? map.getHeight() : 0;

		for (ILogicMovable mv : MovableManager.getAllMovables()) {
			if (mv == null || !mv.isAlive()) continue;
			IPlayer owner = mv.getPlayer();
			if (owner == null) continue;
			EMovableType type = mv.getMovableType();
			if (owner.getPlayerId() == playerId) {
				if (MayorChat.human(type)) citizens++;
				if (type.isSoldier()) {
					soldiers++;
					if (mv.getAction() == EMovableAction.ACTION1) fightingSoldiers++;
					if (mv.getHealth() < type.getHealth() - 0.5f) woundedSoldiers++;
				}
			} else if (owner.getTeamId() != teamId && type.isSoldier() && map != null) {
				ShortPoint2D pos = mv.getPosition();
				if (pos != null && pos.x >= 0 && pos.y >= 0 && pos.x < mapW && pos.y < mapH) {
					IPlayer landOwner = map.getPlayerAt(pos.x, pos.y);
					if (landOwner != null && landOwner.getPlayerId() == playerId) {
						enemiesInTerritory++;
					}
				}
			}
		}

		return new Snapshot(beds, citizens, soldiers, fightingSoldiers, woundedSoldiers,
				enemiesInTerritory, finishedBuildings, constructingBuildings,
				militaryBuildings, foodBuildings, producedGold, producedSoldiers, attackEvents);
	}
}
