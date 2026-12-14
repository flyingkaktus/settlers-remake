package jsettlers.main.swing.firstperson;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/** Painted at twice the display resolution. Only the active panels are cached. */
final class ChatPanel {
	private static final Color BG = new Color(38, 23, 13, 236);
	private static final Color TAG_BG = new Color(30, 18, 10, 248);
	private static final Color BORDER = new Color(0xe4b365);
	private static final Color[] ACCENTS = { BORDER, new Color(0xa6ce97), new Color(0x99c6eb) };
	private static final Color TEXT_COLOR = new Color(0xffedc0);

	static BufferedImage marker(int color, int dots) {
		BufferedImage image = new BufferedImage(56, 32, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		Color accent = ACCENTS[color];
		if (dots == 0) {
			g.setColor(TAG_BG);
			g.fillOval(17, 5, 22, 22);
			g.setColor(accent);
			g.fillOval(20, 8, 16, 16);
		} else {
			g.setColor(BG);
			g.fillRoundRect(1, 1, 54, 30, 26, 26);
			for (int i = 0; i < 3; i++) {
				g.setColor(i < dots ? accent : accent.darker().darker());
				g.fillOval(11 + i * 13, 12, 8, 8);
			}
		}
		g.dispose();
		return image;
	}

	static BufferedImage nameplate(String label) {
		Font font = new Font(Font.SANS_SERIF, Font.BOLD, 24);
		BufferedImage dummy = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
		Graphics2D measure = dummy.createGraphics();
		measure.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		FontMetrics fm = measure.getFontMetrics(font);
		int textW = fm.stringWidth(label);
		int textH = fm.getHeight();
		int ascent = fm.getAscent();
		measure.dispose();

		int padX = 18;
		int padY = 7;
		int w = textW + padX * 2;
		int h = textH + padY * 2;
		BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

		g.setColor(TAG_BG);
		g.fillRoundRect(1, 1, w - 2, h - 2, 16, 16);
		g.setColor(BORDER);
		g.setStroke(new BasicStroke(2.2f));
		g.drawRoundRect(2, 2, w - 5, h - 5, 14, 14);

		g.setFont(font);
		int baseY = (h - textH) / 2 + ascent;
		g.setColor(new Color(14, 8, 4, 210));
		g.drawString(label, padX + 1, baseY + 1);
		g.setColor(TEXT_COLOR);
		g.drawString(label, padX, baseY);
		g.dispose();
		return image;
	}

	static BufferedImage pointer(int color) {
		BufferedImage image = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setColor(new Color(0x26170d));
		g.fillPolygon(new int[]{0, 64, 32}, new int[]{0, 0, 64}, 3);
		g.setColor(ACCENTS[color]);
		g.fillPolygon(new int[]{6, 58, 32}, new int[]{0, 0, 54}, 3);
		g.setColor(new Color(0x321f10));
		g.fillPolygon(new int[]{13, 51, 32}, new int[]{0, 0, 36}, 3);
		g.dispose();
		return image;
	}

	static BufferedImage paint(String text, boolean editor) {
		return paint(null, text, editor);
	}

	static BufferedImage paint(String speaker, String text, boolean editor) {
		return paint(speaker, text, editor, 0);
	}

	static BufferedImage paint(String speaker, String text, boolean editor, int color) {
		Color accent = ACCENTS[color];
		boolean hasSpeaker = !editor && speaker != null && !speaker.isBlank();
		Font font = new Font(editor ? Font.SANS_SERIF : Font.SERIF, Font.BOLD, editor ? 26 : 27);
		Font nameFont = new Font(Font.SANS_SERIF, Font.BOLD, 18);
		Font headerFont = new Font(Font.SANS_SERIF, Font.BOLD, 20);

		BufferedImage dummy = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
		Graphics2D measure = dummy.createGraphics();
		measure.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		FontMetrics fm = measure.getFontMetrics(font);
		FontMetrics nameFm = measure.getFontMetrics(nameFont);

		int limit = editor ? 920 : 580;
		List<String> lines = wrap(editor ? text + "│" : text, fm, limit);

		int lineH = fm.getHeight() + 3;
		int padX = editor ? 26 : 22;
		int textMaxW = lines.stream().mapToInt(fm::stringWidth).max().orElse(0);

		int tagW = 0, tagH = 0, topOffset = 0;
		if (hasSpeaker) {
			tagW = nameFm.stringWidth(speaker) + 22;
			tagH = nameFm.getHeight() + 6;
			topOffset = tagH / 2 + 2;
		}

		int boxW = Math.max(editor ? limit + padX * 2 : textMaxW + padX * 2, hasSpeaker ? tagW + 34 : 0);
		int padTop = editor ? 54 : (hasSpeaker ? tagH / 2 + 10 : 12);
		int padBottom = editor ? 18 : 13;
		int boxH = padTop + lines.size() * lineH - 3 + padBottom;
		int totalH = topOffset + boxH;
		measure.dispose();

		BufferedImage image = new BufferedImage(boxW, totalH, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = image.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

		// Main chatbox body
		g.setColor(BG);
		g.fillRoundRect(0, topOffset, boxW, boxH, 20, 20);
		g.setColor(accent);
		g.setStroke(new BasicStroke(2.2f));
		g.drawRoundRect(3, topOffset + 3, boxW - 7, boxH - 7, 16, 16);

		// Small speaker nameplate perched on the top-left rim of the chatbox
		if (hasSpeaker) {
			int tagX = 14;
			int tagY = 1;
			g.setColor(TAG_BG);
			g.fillRoundRect(tagX, tagY, tagW, tagH, 11, 11);
			g.setColor(accent);
			g.setStroke(new BasicStroke(1.6f));
			g.drawRoundRect(tagX, tagY, tagW, tagH, 11, 11);
			g.setFont(nameFont);
			g.setColor(accent.brighter());
			int nameBase = tagY + (tagH - nameFm.getHeight()) / 2 + nameFm.getAscent();
			g.drawString(speaker, tagX + 11, nameBase);
		} else if (editor) {
			g.setFont(headerFont);
			g.setColor(accent);
			g.drawString("Bürgermeister   ·   Enter  Sprechen   ·   Esc  Abbrechen", padX, topOffset + 34);
		}

		g.setColor(TEXT_COLOR);
		g.setFont(font);
		int baseline = topOffset + padTop + fm.getAscent();
		for (String line : lines) {
			int drawX = (editor || hasSpeaker) ? padX : (boxW - fm.stringWidth(line)) / 2;
			g.drawString(line, drawX, baseline);
			baseline += lineH;
		}
		g.dispose();
		return image;
	}

	private static List<String> wrap(String text, FontMetrics fm, int limit) {
		List<String> lines = new ArrayList<>();
		String rest = text == null ? "" : text;
		while (fm.stringWidth(rest) > limit) {
			int end = rest.length();
			while (end > 1 && fm.stringWidth(rest.substring(0, end)) > limit) end--;
			int space = rest.lastIndexOf(' ', end);
			if (space > 0) end = space;
			lines.add(rest.substring(0, end));
			rest = rest.substring(end).stripLeading();
		}
		lines.add(rest);
		return lines;
	}
}
