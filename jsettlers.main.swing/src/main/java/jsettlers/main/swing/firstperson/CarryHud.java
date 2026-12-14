package jsettlers.main.swing.firstperson;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/** Keyboard prompts for picking up and dropping a material. */
final class CarryHud {
	private CarryHud() {}

	static BufferedImage image(String name) {
		BufferedImage image = new BufferedImage(424, 76, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		String text = name.equals("carry/pick") ? "E   Aufheben" : name.equals("carry/drop") ? "G   Ablegen" : "Platz blockiert";
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(32, 23, 17, 225));
		g.fillRoundRect(2, 2, 420, 72, 22, 22);
		g.setColor(new Color(0xffda86));
		g.drawRoundRect(4, 4, 416, 68, 20, 20);
		g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 35));
		g.drawString(text, (424 - g.getFontMetrics().stringWidth(text)) / 2, 50);
		g.dispose();
		return image;
	}
}
