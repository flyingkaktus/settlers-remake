package jsettlers.common.action;

import jsettlers.common.material.EMaterialType;
import jsettlers.common.position.ShortPoint2D;

/** Capture the exact tile, material and intended direction at key-down. */
public final class CarryMaterialAction extends PointAction {
	public final EMaterialType material;
	public final boolean pickup;

	public CarryMaterialAction(ShortPoint2D position, EMaterialType material, boolean pickup) {
		super(EActionType.CARRY_MATERIAL, position);
		this.material = material;
		this.pickup = pickup;
	}
}
