import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.util.List;

import javax.imageio.ImageIO;

import jsettlers.common.material.EMaterialType;
import jsettlers.common.movable.EDirection;
import jsettlers.common.movable.EMovableAction;
import jsettlers.common.movable.EMovableType;
import jsettlers.common.player.ECivilisation;
import jsettlers.graphics.image.Image;
import jsettlers.graphics.image.SettlerImage;
import jsettlers.graphics.image.SingleImage;
import jsettlers.graphics.map.draw.ImageProvider;
import jsettlers.graphics.map.draw.settlerimages.SettlerImageMap;

/**
 * Exports true in-game figure frames via SettlerImageMap (NO_MATERIAL):
 * still (NO_ACTION) + two walking phases per direction.
 * This avoids material-carrying sequences (e.g. BEARER+STONE) that the
 * first-match export used previously.
 *
 * Usage: FigureFrameExporter <gfxDir> <outDir> <types.tsv>
 * types.tsv columns: name \t MOVABLE_TYPE
 * Writes <outDir>/<name>_<dir>.png, <name>_<dir>_walk0.png, <name>_<dir>_walk1.png
 * and export_log.tsv (name, frame, status).
 */
public class FigureFrameExporter {
	public static void main(String[] args) throws Exception {
		File gfxDir = new File(args[0]);
		File outDir = new File(args[1]);
		outDir.mkdirs();
		String versionId = System.getProperty("settlersVersionId", "default");
		ImageProvider.setLookupPath(gfxDir, versionId);
		SettlerImageMap map = SettlerImageMap.getInstance();

		List<String> lines = Files.readAllLines(new File(args[2]).toPath());
		PrintWriter log = new PrintWriter(new FileWriter(new File(outDir, "export_log.tsv")));
		log.println("file\tstatus\twidth\theight");
		int ok = 0, fail = 0;
		for (String line : lines) {
			if (line.isBlank() || line.startsWith("#")) continue;
			String[] p = line.split("\t");
			String name = p[0];
			EMovableType type = EMovableType.valueOf(p[1]);
			for (EDirection dir : EDirection.VALUES) {
				String dirName = dir.name().toLowerCase(java.util.Locale.ROOT);
				Object[][] frames = {
						{EMovableAction.NO_ACTION, 0f, ""},
						{EMovableAction.WALKING, 0.15f, "_walk0"},
						{EMovableAction.WALKING, 0.65f, "_walk1"},
				};
				for (Object[] fr : frames) {
					String fileName = name + "_" + dirName + fr[2] + ".png";
					try {
						Image im = map.getImageForSettler(ECivilisation.ROMAN, type,
								(EMovableAction) fr[0], EMaterialType.NO_MATERIAL, dir, (Float) fr[1]);
						if (!(im instanceof SingleImage) || im.getWidth() <= 0 || im.getHeight() <= 0) {
							log.println(fileName + "\tEMPTY\t0\t0"); fail++; continue;
						}
						BufferedImage bi = composite((SingleImage) im);
						ImageIO.write(bi, "PNG", new File(outDir, fileName));
						log.println(fileName + "\tOK\t" + bi.getWidth() + "\t" + bi.getHeight()); ok++;
					} catch (Throwable t) {
						log.println(fileName + "\tFAIL:" + t + "\t0\t0"); fail++;
					}
				}
			}
		}
		log.close();
		System.out.println("FRAME_EXPORT_DONE ok=" + ok + " fail=" + fail + " out=" + outDir);
	}

	static BufferedImage composite(SingleImage img) {
		BufferedImage base = img.convertToBufferedImage();
		if (!(img instanceof SettlerImage)) {
			return base;
		}
		SettlerImage settler = (SettlerImage) img;
		SingleImage torso = settler.getTorso();
		if (torso == null || torso.getWidth() <= 0 || torso.getHeight() <= 0) {
			return base;
		}
		int minX = Math.min(img.getOffsetX(), torso.getOffsetX());
		int minY = Math.min(img.getOffsetY(), torso.getOffsetY());
		int maxX = Math.max(img.getOffsetX() + img.getWidth(), torso.getOffsetX() + torso.getWidth());
		int maxY = Math.max(img.getOffsetY() + img.getHeight(), torso.getOffsetY() + torso.getHeight());
		BufferedImage canvas = new BufferedImage(maxX - minX, maxY - minY, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = canvas.createGraphics();
		g.drawImage(torso.convertToBufferedImage(), torso.getOffsetX() - minX, torso.getOffsetY() - minY, null);
		g.drawImage(base, img.getOffsetX() - minX, img.getOffsetY() - minY, null);
		g.dispose();
		return canvas;
	}
}
