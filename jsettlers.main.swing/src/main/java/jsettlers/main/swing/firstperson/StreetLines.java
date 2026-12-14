package jsettlers.main.swing.firstperson;

import jsettlers.logic.movable.civilian.StreetTalk;

/** Edited Muse exchanges, kept local so speech never blocks a game tick. */
final class StreetLines {
	private StreetLines() {}

	private static final String[][] SMALL_TALK = {
		{"Warst du heut schon auf dem Markt?", "Ja, die ganze Gasse roch nach Äpfeln.",
		 "Und hast du welche mitgebracht?", "Zwei. Einen hab ich dir aufgehoben.", "Den großen hoffentlich?", "Der große war für den, der bezahlt hat."},
		{"Halten deine Stiefel den Schlamm noch aus?", "Der linke quietscht bei jedem Schritt.",
		 "Dann weiß ich ja, wer nachts heimschleicht.", "Die Gänse wissen’s auch. Ein Mordslärm!", "Reib die Sohle mit Talg ein.", "Gut, dass du’s sagst. Hab noch welchen."},
		{"Hast du noch warmes Brot bekommen?", "Der Bäcker hat mir die knusprige Ecke geschenkt.",
		 "Mir gibt er immer nur die Krümel.", "Trag ihm mal einen Sack Mehl rein.", "Einen ganzen Sack für eine Ecke Brot?", "Na, die andere Hälfte hab ich schon gegessen."},
		{"Wann hast du heut Feierabend?", "Nach der letzten Kiste. Und einem Schluck Bier.",
		 "Dann wart ich am Brunnen auf dich.", "Bring die Würfel mit, wenn du magst.", "Die aus Bein oder die aus Holz?", "Die aus Holz. Mit den andern gewinnst du immer."},
		{"Später ins Wirtshaus?", "Wenn du diesmal deinen Krug selbst bezahlst!",
		 "Hab ich dir den letzten etwa nicht bezahlt?", "Du hast mir ein Lied dafür gesungen.", "Ein schönes Lied war’s doch!", "Der Wirt hat uns vor die Tür gesetzt."},
		{"Bleibt es morgen trocken?", "Hoffentlich. Mein Mantel ist noch nass von gestern.",
		 "Häng ihn doch beim Schmied auf.", "Das hab ich einmal getan. Sieh mal hier.", "Ei, da passt ja ein Finger durch!", "Ein Funke. Und es war mein Sonntagsmantel."},
		{"Kennst du den Käse vom Marktstand?", "Stinkt herrlich und schmeckt noch besser.",
		 "Was will der Händler für ein Stück?", "Zwei Pfennige. Gegen Eier tauscht er auch.", "Dann bring ich morgen ein paar mit.", "Und ich das Brot. Wir teilen uns den Laib."},
		{"Tut dir der Rücken noch weh?", "Nur wenn ich morgens aufstehen muss.",
		 "Ich nehm dir nachher den schweren Sack ab.", "Das wär mir lieb. Ich trag die Körbe.", "Abgemacht. Wir treffen uns am Tor.", "Ich bin da, sobald die Glocke schlägt."},
		{"Schon wieder Rübensuppe?", "Diesmal mit Pfeffer, stell dir vor!",
		 "Woher hast du denn den Pfeffer?", "Mein Bruder hat ihn vom Hafen mitgebracht.", "Hast du noch ein Körnchen übrig?", "Halt die Hand auf. Aber wehe, du niest!"},
		{"Hat der Schuster deine Sohle geflickt?", "Ja. Nun fehlt mir das Geld fürs Abendbrot.",
		 "Teil mein Brot mit mir.", "Gern. Ich hab noch eine Zwiebel dazu.", "Dann fehlt uns bloß ein Messer.", "Hier, nimm meins. Gib acht, es ist scharf."},
		{"Meinst du, es regnet heut Nacht?", "Meine Knie sagen ja. Die irren selten.",
		 "Dann hol ich lieber die Wäsche rein.", "Und ich deck den Holzstoß ab.", "Soll ich dir die Plane halten?", "Gern. Der Wind zerrt schon dran."},
		{"Hast du die Musikanten am Brunnen gehört?", "Ei, da haben selbst die Tauben getanzt!",
		 "Spielen sie heut Abend wieder?", "Ja, drüben vor der Schenke.", "Dann komm ich mit meiner Flöte.", "Lass die Tauben wenigstens vorher fort!"},
		{"Hilfst du mir nachher mit dem Seil?", "Gewiss. Zu zweit geht’s schneller.",
		 "Hält der alte Knoten noch?", "Kaum. Ich zeig dir einen besseren.", "Den von den Schiffern?", "Genau den. Den kriegst du auch nass wieder auf."},
		{"Hast du die Glocke gehört?", "Ich zähl die Schläge erst wieder zum Feierabend.",
		 "Und wie viele fehlen noch?", "Frag mich nach dem nächsten Schlag.", "Da! Hast du mitgezählt?", "Ach, jetzt hab ich den Anfang vergessen."},
		{"Was hast du da am Ärmel?", "Mehl. Ich kam dem Bäcker zu nahe.",
		 "Und warum ist dein Bart auch weiß?", "Ich musste doch kosten, ob der Teig was taugt.", "Und, taugt er?", "Noch ein Löffel, dann weiß ich’s gewiss."},
		{"Wo ist dein guter Hut geblieben?", "Den trägt jetzt die Vogelscheuche meines Bruders.",
		 "Und bleiben die Krähen nun fort?", "Eine hat ihr Nest darin gebaut.", "Da kriegst du ihn wohl kaum zurück.", "Im Herbst vielleicht, wenn die Jungen fliegen."}
	};
	private static final String[] FRIENDS = {
		"Für dich, alter Freund, hab ich immer Zeit.", "Am alten Tisch beim Ofen?",
		"Ja. Da zieht’s wenigstens nicht.", "Bringst du dein Brettspiel mit?", "Gewiss. Heut hol ich mir den Sieg zurück!"
	};
	private static final String[] GOODBYE = {
		"Die Arbeit ruft. Bis nachher!", "Ein Auftrag! Wir reden später weiter.",
		"Ich muss los. Grüß mir die Deinen!", "Man braucht mich. Hab dich wohl!"
	};
	private static final String[] GREETING = {
		"Herr Bürgermeister, habt Ihr einen Augenblick?", "Gott zum Gruße! Was gibt’s Neues in der Stadt?",
		"Herr Bürgermeister, wie steht’s um unsere Wege?", "Seid gegrüßt! Darf ich Euch etwas fragen?"
	};

	static String greeting(int id, int now, CityNews.Topic news) {
		return news != null ? news.greeting : GREETING[Math.floorMod(id + now / 1000, GREETING.length)];
	}

	static String line(StreetTalk talk, int now, CityNews.Topic news, String otherName) {
		if (talk.farewell()) return GOODBYE[Math.floorMod(talk.speaker(now), GOODBYE.length)];
		int turn = talk.turn(now);
		if (news != null) return news.lines[turn];
		if (talk.friends() && talk.meetings % 5 == 3) {
			return turn == 0 ? "Wie wär’s heut Abend mit einem Krug, " + otherName + "?" : FRIENDS[turn - 1];
		}
		int index = Math.floorMod(talk.first * 31 + talk.second + talk.start / 1000, SMALL_TALK.length);
		return SMALL_TALK[index][turn];
	}
}
