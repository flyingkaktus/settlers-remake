package jsettlers.graphics.map.firstperson;

import go.graphics.GLDrawContext;
import jsettlers.common.buildings.EBuildingType;
import jsettlers.common.map.IGraphicsGrid;
import jsettlers.common.player.ECivilisation;
import jsettlers.graphics.map.MapDrawContext;

/**
 * Optional 3D building renderer for the normal (top-down/isometric) game view.
 * Provided by the platform module; used when -Djsettlers.bird3d=true is set.
 * Buildings with a model are drawn as textured GLB meshes instead of sprites.
 */
public interface IBird3DRenderer {

	boolean hasModel(ECivilisation civilisation, EBuildingType type);

	void drawBird3D(GLDrawContext gl, MapDrawContext context, IGraphicsGrid map, int width, int height);
}
