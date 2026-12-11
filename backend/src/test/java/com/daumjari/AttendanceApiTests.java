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

/** 출석 체크: 회차를 관리하는 사람(생성자)이 시작한 회차의 확정 참가자마다 출석·결석을 표시하고, 참가자는 내 신청에서 본다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AttendanceApiTests extends ApiTestSupport {

	@Autowired
	JdbcTemplate jdbc;

	MockHttpSession owner;

	MockHttpSession member;

	long session;

	long reservation;

	@BeforeEach
	void setUp() throws Exception {
		owner = login(newAccount("att-owner", Role.PARTICIPANT));
		member = login(newAccount("att-member", Role.PARTICIPANT));
		session = idOf(mockMvc.perform(withXsrf(post("/api/sessions"), owner).contentType(MediaType.APPLICATION_JSON)
			.content("{\"title\":\"출석 회차\",\"startsAt\":\"%s\",\"location\":\"온라인\",\"capacity\":3}"
				.formatted(Instant.now().plus(1, ChronoUnit.DAYS)))));
		reservation = idOf(mockMvc.perform(withXsrf(post("/api/sessions/{id}/reservations", session), member)),
				"$.id");
	}

	@Test
	void beforeStartAttendanceIsRejected() throws Exception {
		mark(owner, reservation, "PRESENT").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("ATTENDANCE_BEFORE_START"));
	}

	@Test
	void ownerMarksAfterStartAndParticipantSeesIt() throws Exception {
		start();
		mark(member, reservation, "PRESENT").andExpect(status().isForbidden());
		mark(owner, 999_999L, "PRESENT").andExpect(status().isNotFound());

		mark(owner, reservation, "ABSENT").andExpect(status().isOk()).andExpect(jsonPath("$.attendance").value("ABSENT"));
		mark(owner, reservation, "PRESENT").andExpect(status().isOk());
		mockMvc.perform(get("/api/sessions/{id}/roster", session).session(owner))
			.andExpect(jsonPath("$[0].attendance").value("PRESENT"));
		mockMvc.perform(get("/api/me/reservations").session(member))
			.andExpect(jsonPath("$[?(@.id == %d)].attendance".formatted(reservation)).value("PRESENT"));

		mark(owner, reservation, null).andExpect(status().isOk());
		mockMvc.perform(get("/api/sessions/{id}/roster", session).session(owner))
			.andExpect(jsonPath("$[0].attendance").doesNotExist());
		mark(owner, reservation, "LATE").andExpect(status().isBadRequest());
	}

	@Test
	void rosterShowsEachParticipantsAbsencesAcrossAllSessions() throws Exception {
		start();
		mockMvc.perform(get("/api/sessions/{id}/roster", session).session(owner)).andExpect(jsonPath("$[0].absenceCount").value(0));

		mark(owner, reservation, "ABSENT").andExpect(status().isOk()).andExpect(jsonPath("$.absenceCount").value(1));

		// 다른 사람이 만든 다음 회차의 명단에서도 이 참가자의 결석 횟수가 보인다
		MockHttpSession otherOwner = login(newAccount("att-other-owner", Role.PARTICIPANT));
		long next = idOf(mockMvc.perform(withXsrf(post("/api/sessions"), otherOwner).contentType(MediaType.APPLICATION_JSON)
			.content("{\"title\":\"다음 회차\",\"startsAt\":\"%s\",\"location\":\"온라인\",\"capacity\":3}"
				.formatted(Instant.now().plus(2, ChronoUnit.DAYS)))));
		mockMvc.perform(withXsrf(post("/api/sessions/{id}/reservations", next), member)).andExpect(status().isCreated());
		mockMvc.perform(get("/api/sessions/{id}/roster", next).session(otherOwner))
			.andExpect(jsonPath("$[0].absenceCount").value(1));

		mark(owner, reservation, "PRESENT").andExpect(status().isOk());
		mockMvc.perform(get("/api/sessions/{id}/roster", next).session(otherOwner))
			.andExpect(jsonPath("$[0].absenceCount").value(0));
	}

	private void start() {
		jdbc.update("update study_session set starts_at = ? where id = ?",
				Timestamp.from(Instant.now().minus(1, ChronoUnit.HOURS)), session);
	}

	private ResultActions mark(MockHttpSession who, long reservationId, String value) throws Exception {
		String body = value == null ? "{\"attendance\":null}" : "{\"attendance\":\"" + value + "\"}";
		return mockMvc.perform(withXsrf(put("/api/sessions/{s}/reservations/{r}/attendance", session, reservationId), who)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private static long idOf(ResultActions result) throws Exception {
		return idOf(result, "$.id");
	}

	private static long idOf(ResultActions result, String path) throws Exception {
		return ((Number) JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse()
			.getContentAsString(StandardCharsets.UTF_8), path)).longValue();
	}

}
