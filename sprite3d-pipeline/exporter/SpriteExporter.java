import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.util.List;

import javax.imageio.ImageIO;

import jsettlers.graphics.image.sequence.Sequence;
import jsettlers.graphics.image.SingleImage;
import jsettlers.graphics.map.draw.ImageProvider;

/**
 * Exports original Settlers III sprites (from GFX .dat archives) to PNG files
 * using the game's own DatFileReader/ImageProvider code.
 *
 * Usage: SpriteExporter <gfxDir> <outDir> <manifest.tsv>
 * manifest columns (tab-separated): name \t kind(settler|gui) \t file \t sequence \t index
 * Writes <outDir>/<name>.png and <outDir>/export_log.tsv
 */
public class SpriteExporter {
	public static void main(String[] args) throws Exception {
		File gfxDir = new File(args[0]);
		File outDir = new File(args[1]);
		outDir.mkdirs();
		String versionId = System.getProperty("settlersVersionId", "default");
		ImageProvider.setLookupPath(gfxDir, versionId);
		ImageProvider provider = ImageProvider.getInstance();

		List<String> lines = Files.readAllLines(new File(args[2]).toPath());
		PrintWriter log = new PrintWriter(new FileWriter(new File(outDir, "export_log.tsv")));
		log.println("name\tstatus\twidth\theight");
		int ok = 0, fail = 0;
		for (String line : lines) {
			if (line.isBlank() || line.startsWith("#")) continue;
			String[] p = line.split("\t");
			String name = p[0], kind = p[1];
			int file = Integer.parseInt(p[2]);
			int seq = Integer.parseInt(p[3]);
			int idx = Integer.parseInt(p[4]);
			try {
				SingleImage img;
				if (kind.equals("landscape")) {
					img = (SingleImage) provider.getFileSet(file).getLandscapes().getImageSafe(seq, () -> name);
				} else if (kind.equals("gui")) {
					img = provider.getGuiImage(file, seq, () -> name);
				} else {
					Sequence<? extends jsettlers.graphics.image.Image> sequence = provider.getSettlerSequence(file, seq);
					jsettlers.graphics.image.Image im = sequence.getImageSafe(idx, () -> name);
					img = (SingleImage) im;
				}
				if (img == null || img.getWidth() <= 0 || img.getHeight() <= 0) {
					log.println(name + "\tEMPTY\t0\t0"); fail++; continue;
				}
				int w = img.getWidth(), h = img.getHeight();
				BufferedImage bi = img.convertToBufferedImage(); // handles ABGR->ARGB rotation
				ImageIO.write(bi, "PNG", new File(outDir, name + ".png"));
				log.println(name + "\tOK\t" + w + "\t" + h); ok++;
			} catch (Throwable t) {
				log.println(name + "\tFAIL:" + t + "\t0\t0"); fail++;
			}
		}
		log.close();
		System.out.println("EXPORT_DONE ok=" + ok + " fail=" + fail + " out=" + outDir);
	}
}
