package jsettlers.logic.movable.civilian;

import jsettlers.algorithms.simplebehaviortree.IIntegerSupplier;
import jsettlers.algorithms.simplebehaviortree.IShortSupplier;
import jsettlers.algorithms.simplebehaviortree.Node;
import jsettlers.algorithms.simplebehaviortree.Root;
import jsettlers.common.action.EMoveToType;
import jsettlers.common.map.shapes.HexGridArea;
import jsettlers.common.material.EMaterialType;
import jsettlers.common.movable.EDirection;
import jsettlers.common.movable.EMovableAction;
import jsettlers.common.movable.EMovableType;
import jsettlers.common.player.ECivilisation;
import jsettlers.common.position.ShortPoint2D;
import jsettlers.logic.constants.MatchConstants;
import jsettlers.logic.map.grid.partition.manager.manageables.IManageableBearer;
import jsettlers.logic.map.grid.partition.manager.manageables.interfaces.IBarrack;
import jsettlers.logic.map.grid.partition.manager.materials.interfaces.IMaterialOffer;
import jsettlers.logic.map.grid.partition.manager.materials.interfaces.IMaterialRequest;
import jsettlers.logic.map.grid.partition.manager.materials.offers.EOfferPriority;
import jsettlers.logic.map.grid.partition.manager.objects.WorkerCreationRequest;
import jsettlers.logic.movable.Movable;
import jsettlers.logic.movable.MovableManager;
import jsettlers.logic.movable.interfaces.AbstractMovableGrid;
import jsettlers.logic.movable.interfaces.IBearerMovable;
import jsettlers.logic.movable.interfaces.ILogicMovable;
import jsettlers.logic.player.Player;

import static jsettlers.algorithms.simplebehaviortree.BehaviorTreeHelper.*;

public class BearerMovable extends CivilianMovable implements IBearerMovable, IManageableBearer {

	private static final long serialVersionUID = 1L;

	private IMaterialOffer   offer;
	private IMaterialRequest request;
	private EMaterialType    materialType;

	private IBarrack              barrack;
	private IManageableBearer.IWorkerRequester workerRequester;
	private WorkerCreationRequest workerCreationRequest;

	private boolean registered = false;

	private boolean hasBed;

	public BearerMovable(AbstractMovableGrid grid, ShortPoint2D position, Player player, Movable replace) {
		super(grid, EMovableType.BEARER, position, player, replace);

		if(replace == null) {
			player.getBedInformation().addNewBearer();
			hasBed = true;
		} else {
			hasBed = false;
		}
	}

	static {
		MovableManager.registerBehaviour(EMovableType.BEARER, new Root<>(createBearerBehaviour()));
	}

	@Override
	public ILogicMovable convertTo(EMovableType newMovableType) {
		return createMovable(newMovableType, player, position, grid, this);
	}

	private volatile StreetTalk conversation;
	private int nextVisit, availableAgain;
	private java.util.Map<Integer, Integer> acquaintances;

	public StreetTalk conversation() { return conversation; }

	private void keepHistory(int partner, StreetTalk.History history) {
		if (streetHistories == null) streetHistories = new java.util.LinkedHashMap<>();
		streetHistories.remove(partner);
		if (streetHistories.size() >= 12) streetHistories.remove(streetHistories.keySet().iterator().next());
		streetHistories.put(partner, history);
	}

	private boolean available() {
		return registered && hasBed && !isBusy() && path == null && getAction() == EMovableAction.NO_ACTION
				&& getMaterial() == EMaterialType.NO_MATERIAL && isOnOwnGround()
				&& !grid.isBlockedOrProtected(position.x, position.y);
	}

	private int meetings(int id) {
		return acquaintances == null ? 0 : acquaintances.getOrDefault(id, 0);
	}

	private void remember(int id, int count) {
		if (acquaintances == null) acquaintances = new java.util.LinkedHashMap<>();
		acquaintances.remove(id);
		if (acquaintances.size() >= 12) acquaintances.remove(acquaintances.keySet().iterator().next());
		acquaintances.put(id, count);
	}

	private BearerMovable neighbor(ShortPoint2D tile, int now) {
		if (!grid.isInBounds(tile.x, tile.y)) return null;
		ILogicMovable other = grid.getMovableAt(tile.x, tile.y);
		if (!(other instanceof BearerMovable)) return null;
		BearerMovable peer = (BearerMovable) other;
		return peer.player == player && peer.conversation == null && peer.availableAgain <= now && peer.available() ? peer : null;
	}

	@Override
	protected boolean usesSocialIdle() {
		return available() && !grid.isMarked(position);
	}

	private ShortPoint2D meetingPlace;

	@Override
	protected EDirection idleStep() {
		int now = MatchConstants.clock().getTime();
		if (now < nextVisit) return null;
		if (meetingPlace == null || grid.getPlayerAt(meetingPlace) != player || position.getOnGridDistTo(meetingPlace) > 12) {
			meetingPlace = position;
		}
		// Stagger visits without consuming the economy's random number stream.
		int seed = getID() * 1103515245 + (now / 1000) * 12345;
		nextVisit = now + 3800 + Math.floorMod(seed, 4200);
		EDirection walk = null, face = null;
		BearerMovable partner = null;
		int best = -1;
		// During the break between conversations, take a couple of steps apart.
		boolean strolling = now < availableAgain;
		for (int i = 0; i < 6; i++) {
			EDirection dir = EDirection.VALUES[Math.floorMod(seed+i, 6)];
			ShortPoint2D tile = dir.getNextHexPoint(position);
			// The crowd solver keeps idle bearers roughly two tiles apart.
			// Include both hex rings, but never talk through a wall.
			for (int ring = 0; !strolling && ring < 3; ring++) {
				if (ring > 0 && (!grid.isInBounds(tile.x, tile.y) || grid.isBlocked(tile.x, tile.y))) break;
				ShortPoint2D destination = ring == 0 ? tile : dir.getNeighbor(ring-1).getNextHexPoint(tile);
				BearerMovable peer = neighbor(destination, now);
				if (peer == null) continue;
				int score = Math.min(3, meetings(peer.getID())) * 2 + (ring == 0 ? 1 : 0);
				if (score > best) {
					partner = peer;
					best = score;
					face = EDirection.getApproxDirection(position, destination);
				}
			}
		}
		if (partner == null) {
			// Seek company within a short walk. Re-evaluate after every step so
			// neither the destination nor the bearer is reserved for a visit.
			ShortPoint2D goal = null;
			if (strolling) {
				ShortPoint2D away = grid.calcDecentralizeVector(position.x, position.y);
				goal = new ShortPoint2D(position.x + away.x, position.y + away.y);
			} else if (position.getOnGridDistTo(meetingPlace) >= 6) {
				goal = meetingPlace;
			} else {
				for (ShortPoint2D tile : new HexGridArea(position.x, position.y, 3, 7)) {
					if (neighbor(tile, now) != null) {
						goal = tile;
						break;
					}
				}
			}
			for (int i = 0; i < 6; i++) {
				EDirection dir = EDirection.VALUES[Math.floorMod(seed+i, 6)];
				ShortPoint2D tile = dir.getNextHexPoint(position);
				if (!grid.isInBounds(tile.x, tile.y) || !grid.isFreePosition(tile.x, tile.y)
						|| grid.isProtected(tile.x, tile.y) || grid.getPlayerAt(tile) != player || grid.isMarked(tile)) continue;
				if (walk == null) walk = dir;
				if (goal != null && tile.getOnGridDistTo(goal) < position.getOnGridDistTo(goal)) {
					walk = dir;
					if (!strolling) nextVisit = now + 600;
					break;
				}
			}
			return walk;
		}
		int count = Math.max(meetings(partner.getID()), partner.meetings(getID())) + 1;
		remember(partner.getID(), count);
		partner.remember(getID(), count);
		lookInDirection(face);
		partner.lookInDirection(face.getInverseDirection());
		StreetTalk.History history = streetHistories == null ? null : streetHistories.get(partner.getID());
		if (history == null && partner.streetHistories != null) history = partner.streetHistories.get(getID());
		if (history == null) history = new StreetTalk.History();
		keepHistory(partner.getID(), history);
		partner.keepHistory(getID(), history);
		StreetTalk talk = StreetTalk.begin(getID(), partner.getID(), now, count);
		talk.history = history;
		partner.conversation = conversation = talk;
		return null;
	}

	@Override
	public int timerEvent() {
		if (conversation != null) {
			int now = MatchConstants.clock().getTime();
			if (conversation.active(now) && isAlive() && !isBusy() && isOnOwnGround()
					&& !grid.isBlockedOrProtected(position.x, position.y)) return 150;
			stopTalking();
		}
		return super.timerEvent();
	}

	private void stopTalking() {
		if (conversation != null) {
			int now = MatchConstants.clock().getTime();
			conversation.interrupt(now);
			// Start the stroll after the actual last line, including an early goodbye.
			availableAgain = now + 8900;
			nextVisit = now + 900 + Math.floorMod(getID() ^ conversation.start, 2000);
			conversation = null;
		}
	}

	@Override
	public void push(ILogicMovable pushing) {
		stopTalking();
		super.push(pushing);
	}

	@Override
	public void leavePosition() {
		stopTalking();
		super.leavePosition();
	}

	private void acceptJob() {
		registered = false;
		if (conversation != null) conversation.job(getID(), MatchConstants.clock().getTime());
	}

	@Override
	protected boolean socialPause() { return conversation != null; }

	private static Node<BearerMovable> createBearerBehaviour() {
		return guardSelector(
				fleeIfNecessary(),
				guard(BearerMovable::isHomeless,
					selector(
						idleAction(),
						doRandomly(3/4f,
							selector(
								sequence(
									condition(mov -> mov.player.getCivilisation() != ECivilisation.AMAZON),
									playAction(EMovableAction.HOMELESS1, (short) 1500),
									ignoreFailure(repeatLoop(randomIntFromRange(2, 6),
										selector(
											doRandomly(1/8f, setDirectionNode(mov -> EDirection.VALUES[MatchConstants.random().nextInt(0, EDirection.NUMBER_OF_DIRECTIONS-1)])),
											doRandomly(7/8f, playAction(EMovableAction.HOMELESS_IDLE, randomShortFromRange(1000, 3000))),
											doRandomly(1/2f, playAction(EMovableAction.HOMELESS2, randomShortFromRange(1300, 1700))),
											playAction(EMovableAction.HOMELESS3, randomShortFromRange(1300, 1600))
										)
									)),
									playAction(EMovableAction.HOMELESS4, randomShortFromRange(1100, 1600))
								),
								sequence(
									playAction(EMovableAction.HOMELESS1, (short) 2000),
									playAction(EMovableAction.HOMELESS_IDLE, randomShortFromRange(1000, 3000)),
									playAction(EMovableAction.HOMELESS2, (short) 2000)
								)
							)
						),
						sleep(3000)
					)
				),
				guard(mov -> mov.barrack != null,
					selector(
						sequence(
							goToPos(mov -> mov.barrack.getDoor()),
							condition(mov -> {
								EMovableType soldierType = mov.barrack.popWeaponForBearer();
								if(soldierType == null) return false;

								ShortPoint2D targetPosition = mov.barrack.getSoldierTargetPosition();
								mov.barrack = null;


								mov.player.getEndgameStatistic().incrementAmountOfProducedSoldiers();
								ILogicMovable convertedMovable = mov.convertTo(soldierType);

								// TODO change
								convertedMovable.moveTo(targetPosition, EMoveToType.DEFAULT);
								return true;
							})
						),
						action(BearerMovable::abortJob)
					)
				),
				guard(mov -> mov.workerCreationRequest != null,
					selector(
						sequence(
							selector(
								condition(mov -> mov.offer == null),
								handleOffer()
							),
							action(mov -> {
								EMovableType newMovable = mov.workerCreationRequest.requestedMovableType();
								mov.workerRequester.workerCreationRequestFulfilled(mov.workerCreationRequest);
								mov.workerCreationRequest = null;
								mov.setMaterial(EMaterialType.NO_MATERIAL);
								mov.convertTo(newMovable);
							})
						),
						action(BearerMovable::abortJob)
					)
				),
				guard(mov -> mov.request != null,
					resetAfter(BearerMovable::forceDropMaterial,
						selector(
							sequence(
								handleOffer(),
								goToPos(mov -> mov.request.getPosition(), mov -> mov.request.isActive()),
								crouchDown(
									action(mov -> {
										EMaterialType takeDropMaterial = mov.getMaterial();

										mov.request.deliveryFulfilled();
										mov.request = null;

										mov.setMaterial(EMaterialType.NO_MATERIAL);
										mov.grid.dropMaterial(mov.position, takeDropMaterial, false, false);
									})
								)
							),
							action(BearerMovable::abortJob)
						)
					)
				),
				guard(mov -> !mov.registered,
					action(mov -> {
						mov.offer = null;
						mov.request = null;
						mov.barrack = null;
						mov.materialType = null;
						mov.workerRequester = null;
						mov.workerCreationRequest = null;
						mov.registered = true;
						mov.grid.addJobless(mov);
					})
				),
				doingNothingGuard()
		);
	}

	private static <T extends BearerMovable> IShortSupplier<T> randomShortFromRange(int min, int max) {
		return (mov) -> (short)MatchConstants.random().nextInt(min, max);
	}
	private static <T extends BearerMovable> IIntegerSupplier<T> randomIntFromRange(int min, int max) {
		return (mov) -> MatchConstants.random().nextInt(min, max);
	}

	private boolean isHomeless() {
		if(hasBed) {
			if(!player.getBedInformation().testIfBedStillExists()) {
				hasBed = false;
				abortJob();
			}
		}

		if(!hasBed) {
			if(player.getBedInformation().tryReservingBed()) {
				hasBed = true;
			}
		}

		return !hasBed;

	}

	private static Node<BearerMovable> handleOffer() {
		return sequence(
				goToPos(mov -> mov.offer.getPosition(), mov -> {
					EOfferPriority minimumAcceptedPriority = mov.request != null ? mov.request.getMinimumAcceptedOfferPriority() : EOfferPriority.LOWEST;
					return mov.offer.isStillValid(minimumAcceptedPriority);
				}),
				selector(
					take(mov -> mov.materialType, true),
					sequence(
						action(mov -> {
							// material might have been stolen
							mov.offer.offerTaken();
							mov.offer = null;
						}),
						alwaysFail()
					)
				),
				action(mov -> {
					mov.offer.offerTaken();
					mov.offer = null;
				})
		);
	}

	@Override
	protected void abortJob() {
		forceDropMaterial();

		if(offer != null) offer.distributionAborted();

		if(workerCreationRequest != null) {
			workerRequester.workerCreationRequestFailed(workerCreationRequest);
			workerRequester = null;
			workerCreationRequest = null;
		}

		if(request != null) {
			request.deliveryAborted();
			request = null;
		}

		if(barrack != null) {
			barrack.bearerRequestFailed();
			barrack = null;
		}
	}

	@Override
	public void deliver(EMaterialType materialType, IMaterialOffer offer, IMaterialRequest request) {
		if(!registered) return;

		this.offer = offer;
		this.request = request;
		this.materialType = materialType;
		acceptJob();

		offer.distributionAccepted();
		request.deliveryAccepted();
	}

	@Override
	public boolean becomeWorker(IManageableBearer.IWorkerRequester requester, WorkerCreationRequest workerCreationRequest, IMaterialOffer offer) {
		if(!registered) return false;

		this.workerRequester = requester;
		this.workerCreationRequest = workerCreationRequest;
		this.offer = offer;
		if(offer != null) {
			this.materialType = workerCreationRequest.requestedMovableType().getTool();
			offer.distributionAccepted();
		}
		acceptJob();
		return true;
	}

	@Override
	public boolean becomeSoldier(IBarrack barrack) {
		if(!registered) return false;

		this.barrack = barrack;
		acceptJob();
		return true;
	}

	@Override
	protected void decoupleMovable() {
		stopTalking();
		super.decoupleMovable();

		abortJob();

		if(hasBed) {
			player.getBedInformation().removeBearer();
		}

		grid.removeJobless(this);
	}

	private void forceDropMaterial() {
		EMaterialType carriedMaterial = setMaterial(EMaterialType.NO_MATERIAL);

		if (carriedMaterial != EMaterialType.NO_MATERIAL) {
			grid.dropMaterial(position, carriedMaterial, true, false);
		}
	}
}
