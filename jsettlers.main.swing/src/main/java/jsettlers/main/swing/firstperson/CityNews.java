package jsettlers.main.swing.firstperson;

import jsettlers.common.player.IInGamePlayer;

/** Short-lived news from changes in the local player's simulation counters. */
final class CityNews {
	enum Topic {
		BEDS("Es gibt mehr Schlafplätze.", "Danke für die neuen Betten, Herr Bürgermeister!",
				"Endlich Platz für die neuen Leute!", "Hoffentlich krieg ich ein Bett am Fenster.",
				"Dort weckt dich der Hahn schon vor der Frühmesse.", "Besser der Hahn als dein Schnarchen.",
				"Ich schnarche doch gar nicht!", "Ja, du schläfst ja auch dabei."),
		LOSS("Die Stadt hat Schlafplätze verloren.", "Herr Bürgermeister, wo bringen wir die Leute jetzt unter?",
				"Wo sollen die Leute nun schlafen?", "Bei uns am Herd ist noch Platz.",
				"Ich könnte Stroh für ein Lager besorgen.", "Dann hol ich die Decken vom Dachboden.",
				"Reicht es für zwei?", "Wenn wir zusammenrücken, auch für drei."),
		GOLD("Gerade wurde Gold hergestellt.", "Was habt Ihr mit dem neuen Gold vor, Herr Bürgermeister?",
				"Hast du vom neuen Gold gehört?", "Und ich hab noch immer Löcher im Schuh!",
				"Willst du dir die Sohlen vergolden lassen?", "Mir wär ein Stück Leder lieber.",
				"Ich hab daheim noch einen alten Riemen.", "Bring ihn mit. Der reicht mir für beide Fersen!"),
		RECRUITS("Neue Soldaten wurden ausgebildet.", "Die neuen Rekruten, Herr Bürgermeister – bleiben sie hier?",
				"Hast du die neuen Rekruten gesehen?", "Gestern trugen sie noch Säcke wie wir.",
				"Einer hat mir eben vom Tor aus gewinkt.", "Der lange Bursche mit den roten Haaren?",
				"Genau der. Kennst du ihn?", "Das ist mein Vetter. Seine Mutter platzt vor Stolz."),
		ATTACK("Unsere Stadt wird gerade angegriffen!", "Herr Bürgermeister, Feinde greifen unsere Stadt an!",
				"Hörst du das? Wir werden angegriffen!", "Bei allen Heiligen, ich dachte es wäre nur ein Gerücht!",
				"Unsere Soldaten rennen schon an die Grenze.", "Hoffentlich halten sie die Angreifer auf!",
				"Bring die Vorräte lieber ins Trockene.", "Und du bleib den Kämpfen fern, hörst du?"),
		BUILDING_LOST("Ein Gebäude in der Stadt ging verloren.", "Herr Bürgermeister, wir haben ein Gebäude verloren!",
				"Hast du den Rauch dort drüben gesehen?", "Ein Gebäude ist hin – was für ein Jammer.",
				"Wenigstens kamen die Leute heil heraus.", "Wer soll das alles bloß wieder aufbauen?",
				"Wir packen morgen gemeinsam mit an.", "Wenn nur erstmal wieder Ruhe einkehrt.");

		final String fact, greeting;
		final String[] lines;
		Topic(String fact, String greeting, String... lines) {
			this.fact = fact;
			this.greeting = greeting;
			this.lines = lines;
		}
	}

	private int beds = -1, gold, recruits, expires;
	private Topic current;

	Topic update(int time, IInGamePlayer player) {
		return update(time, player.getBedInformation().getTotalBedAmount(),
				player.getEndgameStatistic().getAmountOfProducedGold(), player.getEndgameStatistic().getAmountOfProducedSoldiers());
	}

	Topic update(int time, int newBeds, int newGold, int newRecruits) {
		Topic event = null;
		if (beds >= 0) {
			if (newBeds != beds) event = newBeds > beds ? Topic.BEDS : Topic.LOSS;
			else if (newGold > gold) event = Topic.GOLD;
			else if (newRecruits > recruits) event = Topic.RECRUITS;
		}
		beds = newBeds;
		gold = newGold;
		recruits = newRecruits;
		if (event != null) {
			current = event;
			expires = time + 30000;
		}
		return time < expires ? current : null;
	}
}
