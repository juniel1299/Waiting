package com.daumjari;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.BeforeEach;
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

import com.daumjari.account.Role;
import com.jayway.jsonpath.JsonPath;

/** 회차 후기: 시작한 회차에서 출석으로 표시된 참가자만 한 번 남긴다 (별점 1~5, 내용). 후기는 누구나 본다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class SessionReviewApiTests extends ApiTestSupport {

	@Autowired
	JdbcTemplate jdbc;

	MockHttpSession owner;

	MockHttpSession present;

	MockHttpSession absent;

	long session;

	long presentReservation;

	long absentReservation;

	@BeforeEach
	void setUp() throws Exception {
		owner = login(newAccount("rv-owner", Role.PARTICIPANT));
		present = login(newAccount("rv-present", Role.PARTICIPANT));
		absent = login(newAccount("rv-absent", Role.PARTICIPANT));
		session = idOf(mockMvc.perform(withXsrf(post("/api/sessions"), owner).contentType(MediaType.APPLICATION_JSON)
			.content("{\"title\":\"후기 회차\",\"startsAt\":\"%s\",\"location\":\"온라인\",\"capacity\":3}"
				.formatted(Instant.now().plus(1, ChronoUnit.DAYS)))));
		presentReservation = idOf(mockMvc.perform(withXsrf(post("/api/sessions/{id}/reservations", session), present)));
		absentReservation = idOf(mockMvc.perform(withXsrf(post("/api/sessions/{id}/reservations", session), absent)));
	}

	@Test
	void onlyAttendeesReviewOnceAfterTheSessionStarts() throws Exception {
		review(present, 5, "좋았어요").andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("REVIEW_NOT_ALLOWED"));

		jdbc.update("update study_session set starts_at = ? where id = ?", Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS)),
				session);
		attendance(presentReservation, "PRESENT");
		attendance(absentReservation, "ABSENT");

		review(absent, 1, "못 갔어요").andExpect(status().isForbidden());
		review(owner, 5, "제가 연 회차").andExpect(status().isForbidden());
		review(present, 6, "별점 범위 밖").andExpect(status().isBadRequest());
		review(present, 4, " ").andExpect(status().isBadRequest());

		review(present, 5, "좋았어요").andExpect(status().isCreated()).andExpect(jsonPath("$.rating").value(5));
		review(present, 3, "두 번째").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REVIEW_EXISTS"));

		MockHttpSession outsider = login(newAccount("rv-outsider", Role.PARTICIPANT));
		mockMvc.perform(get("/api/sessions/{id}/reviews", session).session(outsider))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.count").value(1))
			.andExpect(jsonPath("$.average").value(5.0))
			.andExpect(jsonPath("$.canWrite").value(false))
			.andExpect(jsonPath("$.items[0].body").value("좋았어요"))
			.andExpect(jsonPath("$.items[0].mine").value(false));
		mockMvc.perform(get("/api/sessions/{id}/reviews", session).session(present))
			.andExpect(jsonPath("$.canWrite").value(false))
			.andExpect(jsonPath("$.items[0].mine").value(true));
	}

	@Test
	void attendeeWithoutAReviewCanWrite() throws Exception {
		jdbc.update("update study_session set starts_at = ? where id = ?", Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS)),
				session);
		attendance(presentReservation, "PRESENT");
		mockMvc.perform(get("/api/sessions/{id}/reviews", session).session(present))
			.andExpect(jsonPath("$.canWrite").value(true))
			.andExpect(jsonPath("$.count").value(0));
	}

	private void attendance(long reservationId, String value) throws Exception {
		mockMvc.perform(withXsrf(put("/api/sessions/{s}/reservations/{r}/attendance", session, reservationId), owner)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"attendance\":\"" + value + "\"}")).andExpect(status().isOk());
	}

	private ResultActions review(MockHttpSession who, int rating, String body) throws Exception {
		return mockMvc.perform(withXsrf(post("/api/sessions/{id}/reviews", session), who).contentType(MediaType.APPLICATION_JSON)
			.content("{\"rating\":%d,\"body\":\"%s\"}".formatted(rating, body)));
	}

	private static long idOf(ResultActions result) throws Exception {
		return ((Number) JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse()
			.getContentAsString(StandardCharsets.UTF_8), "$.id")).longValue();
	}

}
