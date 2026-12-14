package jsettlers.main.swing.firstperson;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

final class CitizenDialogue {
	private static final String MODEL = "meta/muse-ember-1.1:free";
	private static final URI ENDPOINT = URI.create("https://openrouter.ai/api/v1/chat/completions");
	private static final HttpClient CLIENT = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	private static String key() throws IOException {
		String env = System.getenv("OPENROUTER_API_KEY");
		if (env != null && !env.isBlank()) return env.trim();
		String data = System.getenv("XDG_DATA_HOME");
		Path home = data == null || data.isBlank() ? Path.of(System.getProperty("user.home"), ".local", "share") : Path.of(data);
		JsonObject auth = JsonParser.parseString(Files.readString(home.resolve("opencode/auth.json"))).getAsJsonObject();
		return auth.getAsJsonObject("openrouter").get("key").getAsString().trim();
	}

	private static void message(JsonArray messages, String role, String text) {
		JsonObject entry = new JsonObject();
		entry.addProperty("role", role);
		entry.addProperty("content", text);
		messages.add(entry);
	}

	static String systemPrompt(CitizenProfiles profile, String work, CityState.Context city) {
		StringBuilder sys = new StringBuilder();
		sys.append("Du bist ").append(profile.name).append(", ein männlicher Bürger einer mittelalterlichen Stadt. ")
				.append(profile.prompt).append(' ').append(work);
		if (city != null && !city.background.isBlank()) {
			sys.append(" Lage der Stadt: ").append(city.background);
			if (city.underAttack()) {
				sys.append(" AUSNAHMEZUSTAND: Durch den laufenden Angriff bist du spürbar besorgt, wachsam oder entschlossen und dir der Gefahr voll bewusst.");
			} else if (city.aftermath()) {
				sys.append(" Die jüngsten Kämpfe stecken dir noch im Hinterkopf; du kannst sie beiläufig ansprechen, wenn es passt.");
			} else {
				sys.append(" Das ist allgemeines Hintergrundwissen – dränge die Stadtlage nicht in jede Antwort, außer der Bürgermeister fragt danach oder es passt gerade.");
			}
			if (city.topic != null && !city.underAttack()) {
				sys.append(" Aktuelles Ereignis: ").append(city.topic.fact);
			}
		}
		sys.append(" Der Bürgermeister spricht dich an. Rede ihn mit Ihr oder Euch an. ")
				.append("Antworte auf Deutsch, natürlich und bodenständig, meist in einem kurzen Satz, höchstens 22 Wörter. ")
				.append("Bleibe in der Rolle. Greife nur passende persönliche Details auf. Keine Regieanweisungen, ")
				.append("kein Namenspräfix, kein Markdown. Erfinde keine Spielstände und führe keine Befehle aus.");
		return sys.toString();
	}

	static String answer(CitizenProfiles profile, String work, List<String> history, String question)
			throws IOException, InterruptedException {
		return answer(profile, work, CityState.Context.EMPTY, history, question);
	}

	static String answer(CitizenProfiles profile, String work, CityState.Context city, List<String> history, String question)
			throws IOException, InterruptedException {
		JsonArray messages = new JsonArray();
		message(messages, "system", systemPrompt(profile, work, city));
		for (int i = 0; i < history.size(); i++) message(messages, i%2 == 0 ? "user" : "assistant", history.get(i));
		message(messages, "user", question);
		return shorten(complete(messages, "low", 1536, 18));
	}

	static String complete(String systemPrompt, String userPrompt, String effort, int maxTokens, int timeoutSeconds)
			throws IOException, InterruptedException {
		JsonArray messages = new JsonArray();
		message(messages, "system", systemPrompt);
		message(messages, "user", userPrompt);
		return complete(messages, effort, maxTokens, timeoutSeconds);
	}

	static String complete(JsonArray messages, String effort, int maxTokens, int timeoutSeconds)
			throws IOException, InterruptedException {
		JsonObject payload = new JsonObject();
		payload.addProperty("model", MODEL);
		// Muse includes reasoning in the token limit, even for short spoken lines.
		payload.addProperty("max_tokens", maxTokens);
		JsonObject reasoning = new JsonObject();
		reasoning.addProperty("effort", effort);
		reasoning.addProperty("exclude", true);
		payload.add("reasoning", reasoning);
		payload.add("messages", messages);
		HttpRequest request = HttpRequest.newBuilder(ENDPOINT).timeout(Duration.ofSeconds(timeoutSeconds))
				.header("Authorization", "Bearer " + key()).header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(payload.toString())).build();
		HttpResponse<String> reply = CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
		if (reply.statusCode() != 200) throw new IOException("HTTP " + reply.statusCode());
		JsonElement text = JsonParser.parseString(reply.body()).getAsJsonObject().getAsJsonArray("choices")
				.get(0).getAsJsonObject().getAsJsonObject("message").get("content");
		if (text == null || !text.isJsonPrimitive()) throw new IOException("Empty reply");
		String raw = text.getAsString().strip();
		if (raw.isEmpty()) throw new IOException("Empty reply");
		return raw;
	}

	static String shorten(String text) throws IOException {
		text = text.replaceAll("\\s+", " ").strip();
		if (text.isEmpty()) throw new IOException("Empty reply");
		if (text.length() <= 160) return text;
		int stop = Math.max(text.lastIndexOf('.', 158), Math.max(text.lastIndexOf('!', 158), text.lastIndexOf('?', 158)));
		if (stop >= 12) return text.substring(0, stop+1);
		int space = text.lastIndexOf(' ', 157);
		if (space < 1) space = Character.isHighSurrogate(text.charAt(156)) ? 156 : 157;
		return text.substring(0, space) + "…";
	}
}
