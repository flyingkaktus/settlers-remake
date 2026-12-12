import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.util.List;

import jsettlers.graphics.image.SingleImage;
import jsettlers.graphics.map.draw.ImageProvider;

/**
 * Dumps GFX image anchors (offsetX/offsetY/width/height) for building sprites.
 * Usage: BuildingAnchorExporter <gfxDir> <manifest.tsv> <out.tsv>
 */
public class BuildingAnchorExporter {
	public static void main(String[] args) throws Exception {
		File gfxDir = new File(args[0]);
		String versionId = System.getProperty("settlersVersionId", "default");
		ImageProvider.setLookupPath(gfxDir, versionId);
		ImageProvider provider = ImageProvider.getInstance();
		PrintWriter log = new PrintWriter(new FileWriter(new File(args[2])));
		log.println("name\toffsetX\toffsetY\twidth\theight");
		for (String line : Files.readAllLines(new File(args[1]).toPath())) {
			if (line.isBlank() || line.startsWith("#")) continue;
			String[] p = line.split("\t");
			String name = p[0];
			int file = Integer.parseInt(p[2]);
			int seq = Integer.parseInt(p[3]);
			int idx = Integer.parseInt(p[4]);
			try {
				Object im = provider.getSettlerSequence(file, seq).getImageSafe(idx, () -> name);
				if (im instanceof SingleImage) {
					SingleImage img = (SingleImage) im;
					log.println(name + "\t" + img.getOffsetX() + "\t" + img.getOffsetY() + "\t" + img.getWidth() + "\t" + img.getHeight());
				} else {
					log.println(name + "\tNA\tNA\tNA\tNA");
				}
			} catch (Throwable t) {
				log.println(name + "\tFAIL\tFAIL\tFAIL\tFAIL");
			}
		}
		log.close();
		System.out.println("ANCHOR_DUMP_DONE");
	}
}
