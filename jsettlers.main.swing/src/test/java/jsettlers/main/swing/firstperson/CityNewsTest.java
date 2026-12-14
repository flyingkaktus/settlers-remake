package jsettlers.main.swing.firstperson;

import org.junit.Test;

import static org.junit.Assert.*;
import static jsettlers.main.swing.firstperson.CityNews.Topic.*;

public class CityNewsTest {
	@Test
	public void onlyChangesGenerateNewsAndRepeatedFramesDoNotRefreshIt() {
		CityNews news = new CityNews();
		assertNull(news.update(100, 30, 2, 4));
		assertEquals(BEDS, news.update(200, 35, 2, 4));
		assertEquals(BEDS, news.update(30199, 35, 2, 4));
		assertNull(news.update(30200, 35, 2, 4));
		assertEquals(LOSS, news.update(30300, 30, 2, 4));
		assertEquals(GOLD, news.update(30400, 30, 3, 4));
		assertEquals(RECRUITS, news.update(30500, 30, 3, 5));
		assertEquals(RECRUITS.greeting, StreetLines.greeting(1, 30500, RECRUITS));
	}
}
