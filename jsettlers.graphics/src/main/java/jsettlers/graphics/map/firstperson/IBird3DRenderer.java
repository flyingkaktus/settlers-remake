package jsettlers.graphics.map.firstperson;

import go.graphics.GLDrawContext;
import jsettlers.common.buildings.EBuildingType;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.material.EMaterialType;
import jsettlers.common.movable.IGraphicsMovable;
import jsettlers.common.player.ECivilisation;
import jsettlers.graphics.map.MapDrawContext;

/**
 * Optional 3D building renderer for the normal (top-down/isometric) game view.
 * Provided by the platform module; used when -Djsettlers.bird3d=true is set.
 * Buildings with a model are drawn as textured GLB meshes instead of sprites.
 */
public interface IBird3DRenderer {

	boolean hasModel(ECivilisation civilisation, EBuildingType type);

	/** True if this movable (settler/animal) has a GLB figure model and its sprite should be skipped. */
	boolean hasFigureModel(IGraphicsMovable movable);

	/** True if this material stack has a GLB item model and its sprite should be skipped. */
	boolean hasItemModel(EMaterialType material);

	/**
	 * True if a GLB tree model exists for the tree at (x,y) with the given growth
	 * progress (1 = adult). Tree variant follows the game's deterministic formula.
	 */
	boolean hasTreeModel(int x, int y, float progress);

	void drawBird3D(GLDrawContext gl, MapDrawContext context, IGraphicsGrid map, int width, int height);
}
