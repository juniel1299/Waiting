package com.daumjari;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.daumjari.account.Account;
import com.daumjari.account.Role;

/** 반복 회차: repeatWeeks 만큼 매주 같은 시각으로 한 번에 만든다 (1~12, 없으면 한 번). 응답은 첫 회차. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class RecurringSessionApiTests extends ApiTestSupport {

	static final Instant FIRST = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void weeklyRepeatCreatesOneSessionPerWeekAtTheSameTimeOwnedByTheCreator() throws Exception {
		Account creator = newAccount("rec-creator", Role.PARTICIPANT);
		String title = "주간 스터디 " + UUID.randomUUID().toString().substring(0, 6);

		create(login(creator), title, 4).andExpect(status().isCreated())
			.andExpect(jsonPath("$.title").value(title))
			.andExpect(jsonPath("$.startsAt").value(FIRST.toString()));

		List<Timestamp> starts = jdbc.queryForList(
				"select starts_at from study_session where title = ? and creator_account_id = ? order by starts_at", Timestamp.class,
				title, creator.getId());
		assertThat(starts).extracting(Timestamp::toInstant)
			.containsExactly(FIRST, FIRST.plus(7, ChronoUnit.DAYS), FIRST.plus(14, ChronoUnit.DAYS), FIRST.plus(21, ChronoUnit.DAYS));
	}

	@Test
	void withoutRepeatOneSessionAndOutOfRangeRepeatIsRejected() throws Exception {
		MockHttpSession session = login(newAccount("rec-range", Role.PARTICIPANT));
		String title = "한 번 " + UUID.randomUUID().toString().substring(0, 6);

		create(session, title, null).andExpect(status().isCreated());
		create(session, title + "a", 0).andExpect(status().isBadRequest());
		create(session, title + "b", 13).andExpect(status().isBadRequest());

		assertThat(jdbc.queryForObject("select count(*) from study_session where title like ?", Integer.class, title + "%"))
			.isEqualTo(1);
	}

	private ResultActions create(MockHttpSession session, String title, Integer repeatWeeks) throws Exception {
		String repeat = repeatWeeks == null ? "" : ",\"repeatWeeks\":" + repeatWeeks;
		return mockMvc.perform(withXsrf(post("/api/sessions"), session).contentType(MediaType.APPLICATION_JSON)
			.content("{\"title\":\"%s\",\"startsAt\":\"%s\",\"location\":\"온라인\",\"capacity\":5%s}".formatted(title, FIRST, repeat)));
	}

}
