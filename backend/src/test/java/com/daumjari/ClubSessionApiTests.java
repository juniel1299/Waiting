package com.daumjari;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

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

/**
 * 모임 회차: 모임 운영자(만든 사람 포함)만 모임 회차를 열고, 모임 회원만 예약·대기 신청한다.
 * 회차는 누구나 볼 수 있고 응답에 모임 이름과 내가 회원인지가 실린다. 모임을 지우면 모임 회차도 지워진다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ClubSessionApiTests extends ApiTestSupport {

	static final Instant STARTS_AT = Instant.now().plus(4, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);

	@Autowired
	JdbcTemplate jdbc;

	MockHttpSession creatorSession;

	MockHttpSession memberSession;

	MockHttpSession outsiderSession;

	long club;

	String clubName;

	@BeforeEach
	void setUp() throws Exception {
		creatorSession = login(newAccount("cs-creator", Role.PARTICIPANT));
		memberSession = login(newAccount("cs-member", Role.PARTICIPANT));
		outsiderSession = login(newAccount("cs-outsider", Role.PARTICIPANT));
		clubName = "회차 모임 " + UUID.randomUUID().toString().substring(0, 6);
		club = ClubFixtures.approvedClub(this, creatorSession, login(newAccount("cs-op", Role.OPERATOR)), clubName);
		mockMvc.perform(withXsrf(post("/api/clubs/{id}/join", club), memberSession)).andExpect(status().isOk());
	}

	@Test
	void onlyClubManagersOpenClubSessions() throws Exception {
		create(memberSession, club).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CLUB_SESSION_FORBIDDEN"));
		create(outsiderSession, club).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CLUB_SESSION_FORBIDDEN"));
		create(creatorSession, 999_999L).andExpect(status().isNotFound());

		create(creatorSession, club).andExpect(status().isCreated())
			.andExpect(jsonPath("$.club.id").value(club))
			.andExpect(jsonPath("$.club.name").value(clubName))
			.andExpect(jsonPath("$.club.member").value(true));
	}

	@Test
	void openingAClubSessionNotifiesOtherMembersOncePerRequest() throws Exception {
		mockMvc.perform(withXsrf(post("/api/sessions"), creatorSession).contentType(MediaType.APPLICATION_JSON)
			.content("{\"title\":\"주간 모임\",\"startsAt\":\"%s\",\"location\":\"온라인\",\"capacity\":5,\"clubId\":%d,\"repeatWeeks\":3}"
				.formatted(STARTS_AT, club)))
			.andExpect(status().isCreated());

		mockMvc.perform(get("/api/me/notifications").session(memberSession))
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].type").value("CLUB_SESSION"))
			.andExpect(jsonPath("$.items[0].sessionTitle").value("주간 모임"))
			.andExpect(jsonPath("$.items[0].clubName").value(clubName));
		mockMvc.perform(get("/api/me/notifications").session(creatorSession))
			.andExpect(jsonPath("$.items[?(@.type == 'CLUB_SESSION')]").isEmpty());
		mockMvc.perform(get("/api/me/notifications").session(outsiderSession))
			.andExpect(jsonPath("$.items.length()").value(0));
	}

	@Test
	void onlyClubMembersReserveOrWaitAndEveryoneSeesTheClub() throws Exception {
		long session = id(create(creatorSession, club, 1));

		mockMvc.perform(get("/api/sessions/{id}", session).session(outsiderSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.club.name").value(clubName))
			.andExpect(jsonPath("$.club.member").value(false));
		mockMvc.perform(withXsrf(post("/api/sessions/{id}/reservations", session), outsiderSession))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CLUB_MEMBERS_ONLY_RESERVATION"));

		mockMvc.perform(withXsrf(post("/api/sessions/{id}/reservations", session), memberSession)).andExpect(status().isCreated());
		mockMvc.perform(withXsrf(post("/api/sessions/{id}/waitlist", session), outsiderSession))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("CLUB_MEMBERS_ONLY_RESERVATION"));

		mockMvc.perform(get("/api/clubs/{id}/sessions", club).session(outsiderSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].id").value(session));
	}

	@Test
	void deletingTheClubDeletesItsSessions() throws Exception {
		long session = id(create(creatorSession, club));
		mockMvc.perform(withXsrf(post("/api/sessions/{id}/reservations", session), memberSession)).andExpect(status().isCreated());

		mockMvc.perform(withXsrf(delete("/api/clubs/{id}", club), creatorSession)).andExpect(status().isNoContent());

		assertThat(jdbc.queryForObject("select count(*) from study_session where id = ?", Integer.class, session)).isZero();
	}

	private ResultActions create(MockHttpSession session, long clubId) throws Exception {
		return create(session, clubId, 5);
	}

	private ResultActions create(MockHttpSession session, long clubId, int capacity) throws Exception {
		return mockMvc.perform(withXsrf(post("/api/sessions"), session).contentType(MediaType.APPLICATION_JSON)
			.content("{\"title\":\"모임 회차\",\"startsAt\":\"%s\",\"location\":\"온라인\",\"capacity\":%d,\"clubId\":%d}"
				.formatted(STARTS_AT, capacity, clubId)));
	}

	private static long id(ResultActions result) throws Exception {
		return ((Number) JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse()
			.getContentAsString(StandardCharsets.UTF_8), "$.id")).longValue();
	}

}
