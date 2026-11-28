package com.daumjari;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.daumjari.account.Account;
import com.daumjari.account.Role;
import com.daumjari.reservation.Reservation;
import com.daumjari.studysession.StudySession;

/**
 * 예약 변경 이력: 상태가 실제로 바뀔 때만 (신청, 이전·이후 상태, 사유, 시각) 한 줄씩 남고, 본인 신청과 관리 가능한 회차만 조회된다.
 * 응답에는 처리자 계정 식별자를 싣지 않는다. 결과는 API 와 SQL 로 함께 확인한다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ReservationHistoryApiTests extends ApiTestSupport {

	static final Instant STARTS_AT = Instant.now().plus(5, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MINUTES);

	static final String MANAGER_PATH = "/api/sessions/{sessionId}/reservations/{id}/history";

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void reserveWaitlistCancelAndPromotionAreRecordedWithTheirReasons() throws Exception {
		Account holder = newAccount("h-holder", Role.PARTICIPANT);
		Account waiter = newAccount("h-waiter", Role.PARTICIPANT);
		Account leaver = newAccount("h-leaver", Role.PARTICIPANT);
		StudySession session = newSession("이력 회차", STARTS_AT, 1);
		MockHttpSession holderSession = login(holder);
		MockHttpSession waiterSession = login(waiter);
		MockHttpSession leaverSession = login(leaver);

		long held = created(post("/api/sessions/{id}/reservations", session.getId()), holderSession);
		long waiting = created(post("/api/sessions/{id}/waitlist", session.getId()), waiterSession);
		long left = created(post("/api/sessions/{id}/waitlist", session.getId()), leaverSession);
		mockMvc.perform(withXsrf(post("/api/reservations/{id}/cancel", left), leaverSession)).andExpect(status().isOk());
		mockMvc.perform(withXsrf(post("/api/reservations/{id}/cancel", held), holderSession)).andExpect(status().isOk());

		assertThat(events(held)).containsExactly("null>CONFIRMED:RESERVED", "CONFIRMED>CANCELLED:CANCELLED_BY_SELF");
		assertThat(events(left)).containsExactly("null>WAITING:WAITLISTED", "WAITING>CANCELLED:CANCELLED_BY_SELF");
		assertThat(events(waiting)).containsExactly("null>WAITING:WAITLISTED", "WAITING>CONFIRMED:PROMOTED_AFTER_CANCEL");
		// 처리자: 본인 행위는 본인, 취소로 생긴 승격은 그 취소를 한 사람(내부 기록, 응답에는 없음)
		assertThat(actor(waiting, "PROMOTED_AFTER_CANCEL")).isEqualTo(holder.getId());
		assertThat(actor(held, "RESERVED")).isEqualTo(holder.getId());

		mockMvc.perform(get("/api/reservations/{id}/history", waiting).session(waiterSession))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.reservationId").value(waiting))
			.andExpect(jsonPath("$.sessionTitle").value("이력 회차"))
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.recordedFromStart").value(true))
			.andExpect(jsonPath("$.legacy").doesNotExist())
			.andExpect(jsonPath("$.events", hasSize(2)))
			.andExpect(jsonPath("$.events[0].reason").value("WAITLISTED"))
			.andExpect(jsonPath("$.events[0].from").doesNotExist())
			.andExpect(jsonPath("$.events[0].to").value("WAITING"))
			.andExpect(jsonPath("$.events[1].reason").value("PROMOTED_AFTER_CANCEL"))
			.andExpect(jsonPath("$.events[1].from").value("WAITING"))
			.andExpect(jsonPath("$.events[1].to").value("CONFIRMED"))
			.andExpect(jsonPath("$.events[1].at").exists())
			.andExpect(jsonPath("$..actorAccountId").isEmpty())
			.andExpect(jsonPath("$..accountId").isEmpty())
			.andExpect(jsonPath("$..loginId").isEmpty());
	}

	@Test
	void capacityIncreasePromotionsAreRecordedAsSuch() throws Exception {
		Account creator = newAccount("h-creator", Role.PARTICIPANT);
		StudySession session = sessionCreatedBy(creator, 1);
		confirmDirectly(session, newAccount("h-filler", Role.PARTICIPANT));
		long first = waitlistAs(newAccount("h-w1", Role.PARTICIPANT), session);
		long second = waitlistAs(newAccount("h-w2", Role.PARTICIPANT), session);
		long third = waitlistAs(newAccount("h-w3", Role.PARTICIPANT), session);

		mockMvc.perform(withXsrf(patch("/api/sessions/{id}/capacity", session.getId()), login(creator))
				.contentType(MediaType.APPLICATION_JSON).content("{\"capacity\":3}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.promotedCount").value(2));

		assertThat(events(first)).containsExactly("null>WAITING:WAITLISTED", "WAITING>CONFIRMED:PROMOTED_BY_CAPACITY");
		assertThat(events(second)).containsExactly("null>WAITING:WAITLISTED", "WAITING>CONFIRMED:PROMOTED_BY_CAPACITY");
		assertThat(events(third)).containsExactly("null>WAITING:WAITLISTED");
		assertThat(actor(first, "PROMOTED_BY_CAPACITY")).isEqualTo(creator.getId());
	}

	@Test
	void withdrawalCancelsActiveReservationsAndPromotesWithWithdrawalReasons() throws Exception {
		Account leaving = newAccount("h-leaving", Role.PARTICIPANT);
		Account waiter = newAccount("h-waiter2", Role.PARTICIPANT);
		StudySession full = newSession("탈퇴 확정 회차", STARTS_AT, 1);
		StudySession other = newSession("탈퇴 대기 회차", STARTS_AT, 1);
		confirmDirectly(other, newAccount("h-other-holder", Role.PARTICIPANT));
		MockHttpSession leavingSession = login(leaving);
		long confirmed = created(post("/api/sessions/{id}/reservations", full.getId()), leavingSession);
		long waitingElsewhere = created(post("/api/sessions/{id}/waitlist", other.getId()), leavingSession);
		long promoted = waitlistAs(waiter, full);

		mockMvc.perform(withXsrf(post("/api/me/withdraw"), leavingSession).contentType(MediaType.APPLICATION_JSON)
				.content("{\"password\":\"%s\"}".formatted(PASSWORD)))
			.andExpect(status().isNoContent());

		assertThat(events(confirmed)).containsExactly("null>CONFIRMED:RESERVED", "CONFIRMED>CANCELLED:CANCELLED_BY_WITHDRAWAL");
		assertThat(events(waitingElsewhere)).containsExactly("null>WAITING:WAITLISTED", "WAITING>CANCELLED:CANCELLED_BY_WITHDRAWAL");
		assertThat(events(promoted)).containsExactly("null>WAITING:WAITLISTED", "WAITING>CONFIRMED:PROMOTED_AFTER_WITHDRAWAL");
		// 탈퇴 뒤에도 기록은 익명화된 계정 행에 이어진다(계정 행은 지우지 않는 기존 정책): 예약·대기·탈퇴 취소 2·승격 1
		assertThat(jdbc.queryForObject("select count(*) from reservation_history where actor_account_id = ?", Long.class,
				leaving.getId())).isEqualTo(5L);
	}

	@Test
	void requestsThatChangeNothingDoNotAddHistory() throws Exception {
		Account me = newAccount("h-same", Role.PARTICIPANT);
		StudySession open = newSession("반복 요청 회차", STARTS_AT, 3);
		StudySession full = newSession("반복 대기 회차", STARTS_AT, 1);
		confirmDirectly(full, newAccount("h-full-holder", Role.PARTICIPANT));
		MockHttpSession session = login(me);

		long reserved = created(post("/api/sessions/{id}/reservations", open.getId()), session);
		mockMvc.perform(withXsrf(post("/api/sessions/{id}/reservations", open.getId()), session)).andExpect(status().isOk());
		long waiting = created(post("/api/sessions/{id}/waitlist", full.getId()), session);
		mockMvc.perform(withXsrf(post("/api/sessions/{id}/waitlist", full.getId()), session)).andExpect(status().isOk());
		mockMvc.perform(withXsrf(post("/api/reservations/{id}/cancel", reserved), session)).andExpect(status().isOk());
		mockMvc.perform(withXsrf(post("/api/reservations/{id}/cancel", reserved), session)).andExpect(status().isOk());

		assertThat(events(reserved)).containsExactly("null>CONFIRMED:RESERVED", "CONFIRMED>CANCELLED:CANCELLED_BY_SELF");
		assertThat(events(waiting)).containsExactly("null>WAITING:WAITLISTED");
	}

	@Test
	void onlyTheOwnerAndSessionManagersCanReadHistoryAndDemoStaysIsolated() throws Exception {
		Account creator = newAccount("h-owner", Role.PARTICIPANT);
		Account participant = newAccount("h-part", Role.PARTICIPANT);
		Account stranger = newAccount("h-stranger", Role.PARTICIPANT);
		Account operator = newAccount("h-op", Role.OPERATOR);
		StudySession session = sessionCreatedBy(creator, 2);
		MockHttpSession participantSession = login(participant);
		long reservation = created(post("/api/sessions/{id}/reservations", session.getId()), participantSession);
		MockHttpSession strangerSession = login(stranger);

		// 본인 경로: 남의 신청은 존재를 드러내지 않는다
		mockMvc.perform(get("/api/reservations/{id}/history", reservation).session(strangerSession))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("RESERVATION_NOT_FOUND"));
		// 관리 경로: 생성자·운영자만, 처리자 계정 식별자 없이
		mockMvc.perform(get(MANAGER_PATH, session.getId(), reservation).session(login(creator)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.events[0].reason").value("RESERVED"))
			.andExpect(jsonPath("$..actorAccountId").isEmpty())
			.andExpect(jsonPath("$..loginId").isEmpty());
		mockMvc.perform(get(MANAGER_PATH, session.getId(), reservation).session(login(operator)))
			.andExpect(status().isOk());
		mockMvc.perform(get(MANAGER_PATH, session.getId(), reservation).session(participantSession))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("NOT_SESSION_OWNER"));
		mockMvc.perform(get(MANAGER_PATH, session.getId(), reservation).session(strangerSession))
			.andExpect(status().isForbidden());
		// 다른 회차 경로로 신청을 가리켜도 그 회차의 신청이 아니면 404
		StudySession otherOwned = sessionCreatedBy(stranger, 2);
		mockMvc.perform(get(MANAGER_PATH, otherOwned.getId(), reservation).session(strangerSession))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("RESERVATION_NOT_FOUND"));
		// 데모 방문자: 일반 회차 신청 이력은 볼 수 없고, 데모 회차는 관리 경로로 드러나지 않는다
		MvcResult demo = mockMvc.perform(withXsrf(post("/api/demo/start"), null).with(r -> {
			r.setRemoteAddr("100.64.9." + (int) (Math.random() * 200 + 1));
			return r;
		})).andExpect(status().isCreated()).andReturn();
		MockHttpSession visitor = (MockHttpSession) demo.getRequest().getSession(false);
		long demoSession = Long.parseLong(demo.getResponse().getContentAsString().replaceAll(".*\"sessionId\":(\\d+).*", "$1"));
		mockMvc.perform(get("/api/reservations/{id}/history", reservation).session(visitor))
			.andExpect(status().isNotFound());
		long sample = jdbc.queryForObject("select min(id) from reservation where study_session_id = ?", Long.class, demoSession);
		mockMvc.perform(get(MANAGER_PATH, demoSession, sample).session(login(operator)))
			.andExpect(status().isNotFound());
		mockMvc.perform(get(MANAGER_PATH, demoSession, sample).session(visitor))
			.andExpect(status().isNotFound());
	}

	@Test
	void reservationsMadeBeforeHistoryStartedSayHowFarTheRecordGoes() throws Exception {
		Account me = newAccount("h-legacy", Role.PARTICIPANT);
		StudySession session = newSession("도입 전 회차", STARTS_AT, 3);
		StudySession cancelledSession = newSession("도입 전 취소 회차", STARTS_AT, 3);
		// 이력 도입 전 신청: 서비스를 거치지 않고 행만 있는 상태
		Reservation legacy = confirmDirectly(session, me);
		Reservation legacyCancelled = confirmDirectly(cancelledSession, me);
		jdbc.update("update reservation set status = 'CANCELLED', cancelled_at = created_at + interval '1 hour' where id = ?",
				legacyCancelled.getId());
		MockHttpSession mine = login(me);

		mockMvc.perform(get("/api/reservations/{id}/history", legacy.getId()).session(mine))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.recordedFromStart").value(false))
			.andExpect(jsonPath("$.legacy.createdAt").exists())
			.andExpect(jsonPath("$.legacy.cancelledAt").doesNotExist())
			.andExpect(jsonPath("$.events", hasSize(0)));
		mockMvc.perform(get("/api/reservations/{id}/history", legacyCancelled.getId()).session(mine))
			.andExpect(jsonPath("$.recordedFromStart").value(false))
			.andExpect(jsonPath("$.legacy.cancelledAt").exists())
			.andExpect(jsonPath("$.events", hasSize(0)));

		// 도입 뒤 변경부터는 기록된다. 처음 상태는 여전히 기록 없음, 취소 시각은 이제 이력에 있으므로 legacy 에서 빠진다
		mockMvc.perform(withXsrf(post("/api/reservations/{id}/cancel", legacy.getId()), mine)).andExpect(status().isOk());
		mockMvc.perform(get("/api/reservations/{id}/history", legacy.getId()).session(mine))
			.andExpect(jsonPath("$.recordedFromStart").value(false))
			.andExpect(jsonPath("$.legacy.createdAt").exists())
			.andExpect(jsonPath("$.legacy.cancelledAt").doesNotExist())
			.andExpect(jsonPath("$.events", hasSize(1)))
			.andExpect(jsonPath("$.events[0].reason").value("CANCELLED_BY_SELF"));
	}

	@Test
	void deletingASessionRemovesItsReservationsAndTheirHistory() throws Exception {
		Account creator = newAccount("h-del-owner", Role.PARTICIPANT);
		StudySession session = sessionCreatedBy(creator, 1);
		long reserved = reserveAs(newAccount("h-del-a", Role.PARTICIPANT), session);
		long waiting = waitlistAs(newAccount("h-del-b", Role.PARTICIPANT), session);
		assertThat(historyCount(List.of(reserved, waiting))).isEqualTo(2L);

		mockMvc.perform(withXsrf(delete("/api/sessions/{id}", session.getId()), login(creator)))
			.andExpect(status().isNoContent());

		assertThat(historyCount(List.of(reserved, waiting))).isZero();
		assertThat(jdbc.queryForObject("select count(*) from reservation where study_session_id = ?", Long.class,
				session.getId())).isZero();
	}

	@Test
	void usageCountersKeepTheirMeaning() throws Exception {
		Account me = newAccount("h-usage", Role.PARTICIPANT);
		StudySession session = newSession("집계 회차", STARTS_AT, 3);
		long confirmedBefore = usage("RESERVATION_CONFIRMED");
		long cancelledBefore = usage("RESERVATION_CANCELLED");
		MockHttpSession mine = login(me);
		long id = created(post("/api/sessions/{id}/reservations", session.getId()), mine);
		mockMvc.perform(withXsrf(post("/api/reservations/{id}/cancel", id), mine)).andExpect(status().isOk());
		mockMvc.perform(withXsrf(post("/api/reservations/{id}/cancel", id), mine)).andExpect(status().isOk());
		assertThat(usage("RESERVATION_CONFIRMED") - confirmedBefore).isEqualTo(1);
		assertThat(usage("RESERVATION_CANCELLED") - cancelledBefore).isEqualTo(1);
	}

	// --- 준비·확인 도우미 ---

	private long created(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
			MockHttpSession session) throws Exception {
		return idOf(mockMvc.perform(withXsrf(request, session)).andExpect(status().isCreated()).andReturn());
	}

	private StudySession sessionCreatedBy(Account creator, int capacity) {
		StudySession session = newSession("관리 회차", STARTS_AT, capacity);
		jdbc.update("update study_session set creator_account_id = ? where id = ?", creator.getId(), session.getId());
		return session;
	}

	private long reserveAs(Account account, StudySession session) throws Exception {
		return created(post("/api/sessions/{id}/reservations", session.getId()), login(account));
	}

	private long waitlistAs(Account account, StudySession session) throws Exception {
		return created(post("/api/sessions/{id}/waitlist", session.getId()), login(account));
	}

	private static long idOf(MvcResult result) throws Exception {
		return Long.parseLong(result.getResponse().getContentAsString().replaceAll("^\\{\"id\":(\\d+).*", "$1"));
	}

	/** "이전>이후:사유" 를 발생 순서대로. 신청 생성은 이전 상태가 null. */
	private List<String> events(long reservationId) {
		return jdbc.queryForList("""
				select coalesce(from_status, 'null') || '>' || to_status || ':' || reason
				from reservation_history where reservation_id = ? order by id
				""", String.class, reservationId);
	}

	private Long actor(long reservationId, String reason) {
		return jdbc.queryForObject("select actor_account_id from reservation_history where reservation_id = ? and reason = ?",
				Long.class, reservationId, reason);
	}

	private long historyCount(List<Long> reservationIds) {
		return jdbc.queryForObject("select count(*) from reservation_history where reservation_id = any(?)", Long.class,
				(Object) reservationIds.toArray(Long[]::new));
	}

	private long usage(String metric) {
		return jdbc.queryForObject("select coalesce(sum(count), 0) from usage_daily where metric = ?", Long.class, metric);
	}

}
