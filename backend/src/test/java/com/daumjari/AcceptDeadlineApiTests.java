package com.daumjari;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.daumjari.reservation.ReservationService;
import com.jayway.jsonpath.JsonPath;

/**
 * 대기 확정 수락 기한: 대기에서 확정된 사람은 2시간 안에 '참석할게요'를 눌러야 한다. 기한이 지나면 취소되고 다음 대기자가 확정된다.
 * 회차가 2시간 안에 시작하면 기한 없이 바로 확정이다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class AcceptDeadlineApiTests extends ApiTestSupport {

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	ReservationService reservationService;

	MockHttpSession first;

	MockHttpSession second;

	MockHttpSession third;

	long session;

	long firstReservation;

	long secondReservation;

	long thirdReservation;

	@BeforeEach
	void setUp() throws Exception {
		MockHttpSession owner = login(newAccount("acc-owner", Role.PARTICIPANT));
		first = login(newAccount("acc-first", Role.PARTICIPANT));
		second = login(newAccount("acc-second", Role.PARTICIPANT));
		third = login(newAccount("acc-third", Role.PARTICIPANT));
		session = idOf(mockMvc.perform(withXsrf(post("/api/sessions"), owner).contentType(MediaType.APPLICATION_JSON)
			.content("{\"title\":\"수락 회차\",\"startsAt\":\"%s\",\"location\":\"온라인\",\"capacity\":1}"
				.formatted(Instant.now().plus(3, ChronoUnit.DAYS)))));
		firstReservation = idOf(mockMvc.perform(withXsrf(post("/api/sessions/{id}/reservations", session), first)));
		secondReservation = idOf(mockMvc.perform(withXsrf(post("/api/sessions/{id}/waitlist", session), second)));
		thirdReservation = idOf(mockMvc.perform(withXsrf(post("/api/sessions/{id}/waitlist", session), third)));
	}

	@Test
	void promotedWaiterHasTwoHoursToAcceptAndOnlyTheOwnerCanAccept() throws Exception {
		Instant before = Instant.now();
		cancel(first, firstReservation);

		Timestamp acceptBy = jdbc.queryForObject("select accept_by from reservation where id = ?", Timestamp.class, secondReservation);
		assertThat(acceptBy.toInstant()).isBetween(before.plus(2, ChronoUnit.HOURS).minusSeconds(5),
				Instant.now().plus(2, ChronoUnit.HOURS).plusSeconds(5));
		mockMvc.perform(get("/api/me/reservations").session(second))
			.andExpect(jsonPath("$[?(@.id == %d)].acceptBy".formatted(secondReservation)).isNotEmpty());

		mockMvc.perform(get("/api/me/notifications").session(second))
			.andExpect(jsonPath("$.items[0].type").value("PROMOTED"))
			.andExpect(jsonPath("$.items[0].acceptBy").isNotEmpty());
		accept(third, secondReservation).andExpect(status().isNotFound());
		accept(second, secondReservation).andExpect(status().isOk()).andExpect(jsonPath("$.acceptBy").doesNotExist());
		accept(second, secondReservation).andExpect(status().isOk());
		assertThat(jdbc.queryForObject("select accept_by from reservation where id = ?", Timestamp.class, secondReservation)).isNull();
		mockMvc.perform(get("/api/me/notifications").session(second)).andExpect(jsonPath("$.items[0].acceptBy").doesNotExist());
	}

	@Test
	void missedDeadlineCancelsAndPromotesTheNextWaiter() throws Exception {
		cancel(first, firstReservation);
		jdbc.update("update reservation set accept_by = ? where id = ?", Timestamp.from(Instant.now().minusSeconds(60)), secondReservation);

		assertThat(reservationService.expireOverdueAcceptances()).isEqualTo(1);

		assertThat(statusOf(secondReservation)).isEqualTo("CANCELLED");
		assertThat(statusOf(thirdReservation)).isEqualTo("CONFIRMED");
		assertThat(jdbc.queryForObject("select accept_by from reservation where id = ?", Timestamp.class, thirdReservation)).isNotNull();
		assertThat(jdbc.queryForList("select reason from reservation_history where reservation_id = ? order by id", String.class,
				secondReservation)).containsExactly("WAITLISTED", "PROMOTED_AFTER_CANCEL", "CANCELLED_ACCEPT_EXPIRED");
		accept(second, secondReservation).andExpect(status().isConflict());
		assertThat(reservationService.expireOverdueAcceptances()).isZero();
	}

	@Test
	void noDeadlineWhenTheSessionStartsWithinTwoHours() throws Exception {
		jdbc.update("update study_session set starts_at = ? where id = ?", Timestamp.from(Instant.now().plus(90, ChronoUnit.MINUTES)),
				session);
		cancel(first, firstReservation);

		assertThat(statusOf(secondReservation)).isEqualTo("CONFIRMED");
		assertThat(jdbc.queryForObject("select accept_by from reservation where id = ?", Timestamp.class, secondReservation)).isNull();
	}

	private String statusOf(long reservationId) {
		return jdbc.queryForObject("select status from reservation where id = ?", String.class, reservationId);
	}

	private void cancel(MockHttpSession who, long reservationId) throws Exception {
		mockMvc.perform(withXsrf(post("/api/reservations/{id}/cancel", reservationId), who)).andExpect(status().isOk());
	}

	private ResultActions accept(MockHttpSession who, long reservationId) throws Exception {
		return mockMvc.perform(withXsrf(post("/api/reservations/{id}/accept", reservationId), who));
	}

	private static long idOf(ResultActions result) throws Exception {
		return ((Number) JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse()
			.getContentAsString(StandardCharsets.UTF_8), "$.id")).longValue();
	}

}
