package jsettlers.main.swing.firstperson;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/** Reusable local roles. The simulation saves each citizen's id across job changes and reloads. */
final class CitizenProfiles {
	private static final int SIZE = 4096;
	private static final String[] NAMES = ("Albrecht Berthold Conrad Dietrich Eckart Friedrich Gerwin Heinrich "
			+ "Jakob Konrad Lorenz Martin Niklas Oswald Peter Ruprecht Stefan Ulrich Veit Walther "
			+ "Baldwin Bruno Emmerich Ferdinand Gernot Hartwig Hermann Johann Karl Kilian Ludwig Magnus "
			+ "Manfred Norbert Oskar Paul Rainer Reinhard Richard Roland Rudolf Siegfried Theodor Thomas "
			+ "Volker Werner Wolfram Wolfgang Arnold Anselm Burchard Caspar Dietmar Egon Eberhard "
			+ "Franz Georg Gottfried Hans Hugo Lambert Matthias Otto Wilhelm").split(" ");
	// Names used in slots 20–47 of the original database.
	private static final String[] LEGACY_NAMES = ("Adelheid Berta Clara Dorothea Else Gertrud Hedwig Ida Jutta Katharina Lene Margret "
			+ "Agnes Almut Anna Barbara Brigitta Elisabeth Eva Grete Hilde Irma Johanna Kunigunde "
			+ "Lisbeth Mechthild Ottilie Rike").split(" ");
	private static final String[] BYNAMES = ("Auer Bach Baumann Beck Berg Binder Blum Bock Brandt Braun Brückner Busch Dietz Dorn Eber Eder "
			+ "Engel Falk Fink Fischer Frank Frey Fuchs Graf Hahn Hartmann Hecht Heiden Helm Hirsch Hofmann Horn "
			+ "Jäger Kaiser Keller Kern Klein Koch Krämer Kraus Lang Lenz Lorber Lutz Maier Mehl Moser Müller "
			+ "Nagel Pfaff Reuter Roth Sauer Schmid Schreiber Stein Sturm Vogt Weber Weiß Winter Wolf Wurm Ziegler").split(" ");
	private static final String[] VOICES = {
		"Du bist wortkarg und wägest jedes Wort.", "Du spottest trocken, auch über dich selbst.",
		"Du bist gastfreundlich und fragst gern nach.", "Du redest geradeheraus, auch mit hohen Herren.",
		"Du bist schüchtern, aber bei deinem Handwerk blühst du auf.", "Du bist geschäftstüchtig und feilschst gern.",
		"Du bist ein wenig abergläubisch und achtest auf Vorzeichen.", "Du nimmst es genau mit Maßen und Münzen.",
		"Du bist ein warmherziger Plauderer mit einem feinen Ohr für Gerüchte.", "Du bist stolz und duldest keinen Spott über deine Arbeit.",
		"Du bist friedfertig und schlichtest Streit.", "Du bist ungeduldig, denn die Arbeit wartet."
	};
	private static final String[] ROOTS = {
		"Du bist am Mühlbach aufgewachsen.", "Deine Mutter flickte die Netze der Fischer.",
		"Als Kind hast du vor den Toren Schafe gehütet.", "Du bist mit einem Tuchhändler in die Stadt gekommen.",
		"Du kennst die alten Wege durch den Wald.", "Dein Vater buk das Brot für die Marktleute.",
		"Du hast früher in einer Herberge ausgeholfen.", "Deine Familie wohnt seit drei Generationen am Brunnen.",
		"Du hast eine Zeit lang auf einem Flusskahn gelebt.", "Deine Schwester verkauft Kräuter am Markt."
	};
	private static final String[] CONCERNS = {
		"Du sparst auf ein eigenes Häuschen.", "Durch dein Dach tropft der Regen.",
		"Du hoffst auf einen guten Preis für Roggen.", "Abends schnitzt du kleine Tiere für die Kinder.",
		"Du freust dich auf den nächsten Jahrmarkt.", "Du sorgst dich um die Ernte deines Bruders.",
		"Du würdest gern lesen lernen.", "Du suchst ein gutes Paar Winterstiefel.",
		"Du singst gern bei der Arbeit.", "Am liebsten sitzt du abends mit Freunden am Feuer."
	};

	final String name, prompt;
	private CitizenProfiles(String name, String prompt) {
		this.name = name;
		this.prompt = prompt;
	}

	private static CitizenProfiles generate(int index) {
		Random random = new Random(317L + 104729L * index);
		String name = NAMES[index % NAMES.length] + " " + BYNAMES[index / NAMES.length % BYNAMES.length];
		return new CitizenProfiles(name, VOICES[random.nextInt(VOICES.length)] + " "
				+ ROOTS[random.nextInt(ROOTS.length)] + " " + CONCERNS[random.nextInt(CONCERNS.length)]);
	}

	static Map<Integer, CitizenProfiles> load(Path file) {
		Map<Integer, CitizenProfiles> profiles = new HashMap<>();
		try {
			Files.createDirectories(file.getParent());
			Class.forName("org.sqlite.JDBC");
			try (Connection db = DriverManager.getConnection("jdbc:sqlite:" + file);
					Statement sql = db.createStatement()) {
				sql.execute("CREATE TABLE IF NOT EXISTS citizen (id INTEGER PRIMARY KEY, name TEXT NOT NULL, prompt TEXT NOT NULL)");
				db.setAutoCommit(false);
				// Replace only the old given names. Keep surnames and edited prompts.
				try (PreparedStatement rename = db.prepareStatement(
						"UPDATE citizen SET name = ? || substr(name, instr(name, ' ')) WHERE name LIKE ?")) {
					for (int i = 0; i < LEGACY_NAMES.length; i++) {
						rename.setString(1, NAMES[20+i]);
						rename.setString(2, LEGACY_NAMES[i] + " %");
						rename.addBatch();
					}
					rename.executeBatch();
				}
				try (ResultSet rows = sql.executeQuery("SELECT id,name,prompt FROM citizen")) {
					while (rows.next()) profiles.put(rows.getInt(1), new CitizenProfiles(rows.getString(2), rows.getString(3)));
				}
				try (PreparedStatement insert = db.prepareStatement("INSERT OR IGNORE INTO citizen VALUES (?,?,?)")) {
					for (int i = 0; i < SIZE; i++) {
						if (profiles.containsKey(i)) continue;
						CitizenProfiles profile = generate(i);
						profiles.put(i, profile);
						insert.setInt(1, i);
						insert.setString(2, profile.name);
						insert.setString(3, profile.prompt);
						insert.addBatch();
					}
					insert.executeBatch();
					db.commit();
				}
			}
		} catch (SQLException | java.io.IOException | ClassNotFoundException | LinkageError e) {
			System.err.println("[Bürger] Lokale Datenbank nicht verfügbar, verwende Profile im Speicher.");
		}
		return profiles;
	}

	static CitizenProfiles forId(Map<Integer, CitizenProfiles> profiles, int id) {
		// Odd multiplier permutes all 4096 entries before any name repeats.
		long number = (long) id - Integer.MIN_VALUE;
		int index = (int) ((number * 1543 + 73) % SIZE);
		CitizenProfiles profile = profiles.get(index);
		if (profile == null) profile = generate(index);
		if (number < SIZE) return profile;
		return new CitizenProfiles(profile.name, profile.prompt + " Dein Haus trägt die Nummer " + (number / SIZE + 1) + ".");
	}
}
