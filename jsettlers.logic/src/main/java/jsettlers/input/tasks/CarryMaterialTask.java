package jsettlers.input.tasks;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import jsettlers.common.action.CarryMaterialAction;
import jsettlers.common.material.EMaterialType;
import jsettlers.common.position.ShortPoint2D;

public final class CarryMaterialTask extends SimpleGuiTask {
	private CarryMaterialAction action;

	public CarryMaterialTask() {}

	public CarryMaterialTask(byte playerId, CarryMaterialAction action) {
		super(EGuiAction.CARRY_MATERIAL, playerId);
		this.action = action;
	}

	public CarryMaterialAction getAction() {
		return action;
	}

	@Override
	protected void serializeTask(DataOutputStream out) throws IOException {
		super.serializeTask(out);
		serializePosition(out, action.getPosition());
		out.writeByte(action.material.ordinal());
		out.writeBoolean(action.pickup);
	}

	@Override
	protected void deserializeTask(DataInputStream in) throws IOException {
		super.deserializeTask(in);
		ShortPoint2D position = deserializePosition(in);
		int index = in.readUnsignedByte();
		if (index >= EMaterialType.VALUES.length) throw new IOException("Invalid material");
		action = new CarryMaterialAction(position, EMaterialType.VALUES[index], in.readBoolean());
	}
}
