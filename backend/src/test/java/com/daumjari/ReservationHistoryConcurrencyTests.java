package com.daumjari;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.daumjari.account.Account;
import com.daumjari.account.AccountRepository;
import com.daumjari.account.Role;
import com.daumjari.reservation.Reservation;
import com.daumjari.reservation.ReservationRepository;
import com.daumjari.studysession.StudySession;
import com.daumjari.studysession.StudySessionRepository;

/**
 * 실제 톰캣 포트 + 실제 PostgreSQL, 두 요청을 동시에 출발시킨다. 같은 계정의 중복 예약·반복 취소는 이력을 한 번만 남기고,
 * 회차 삭제와 신청 변경이 겹쳐도 신청 없는 이력(고아)이 남지 않는다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Testcontainers(disabledWithoutDocker = true)
class ReservationHistoryConcurrencyTests {

	static final int REPEAT = 10;

	static final String PASSWORD = "history-race-pass-1!";

	static HttpTestClient alice;

	static HttpTestClient owner;

	static Account aliceAccount;

	static Account ownerAccount;

	@Value("${local.server.port}")
	int port;

	@Autowired
	AccountRepository accounts;

	@Autowired
	StudySessionRepository sessions;

	@Autowired
	ReservationRepository reservations;

	@Autowired
	PasswordEncoder passwordEncoder;

	@Autowired
	JdbcTemplate jdbc;

	@BeforeEach
	void loginOnce() throws Exception {
		if (alice != null) {
			return;
		}
		aliceAccount = newAccount("hr-alice");
		ownerAccount = newAccount("hr-owner");
		alice = HttpTestClient.login("http://localhost:" + port, aliceAccount.getLoginId(), PASSWORD);
		owner = HttpTestClient.login("http://localhost:" + port, ownerAccount.getLoginId(), PASSWORD);
	}

	@RepeatedTest(REPEAT)
	void sameAccountDuplicateReserveRaceRecordsOneEvent() throws Exception {
		StudySession session = newSession(5);

		List<HttpResponse<String>> responses = HttpTestClient.race(() -> alice.reserve(session.getId()),
				() -> alice.reserve(session.getId()));

		assertThat(responses).extracting(HttpResponse::statusCode).containsExactlyInAnyOrder(201, 200);
		assertThat(historyOfSession(session.getId())).containsExactly("null>CONFIRMED:RESERVED");
	}

	@RepeatedTest(REPEAT)
	void repeatedCancelRaceRecordsOneCancellation() throws Exception {
		StudySession session = newSession(5);
		long id = idOf(alice.reserve(session.getId()).body());

		List<HttpResponse<String>> responses = HttpTestClient.race(() -> alice.cancel(id), () -> alice.cancel(id));

		assertThat(responses).extracting(HttpResponse::statusCode).containsOnly(200);
		assertThat(historyOfSession(session.getId())).containsExactly("null>CONFIRMED:RESERVED",
				"CONFIRMED>CANCELLED:CANCELLED_BY_SELF");
	}

	@RepeatedTest(REPEAT)
	void deletingASessionWhileItsReservationsChangeLeavesNoOrphanHistory() throws Exception {
		StudySession session = newSession(1);
		jdbc.update("update study_session set creator_account_id = ? where id = ?", ownerAccount.getId(), session.getId());
		Reservation held = reservations.save(Reservation.confirm(session, newAccount("hr-holder"), Instant.now()));
		long mine = idOf(alice.waitlist(session.getId()).body());

		List<HttpResponse<String>> responses = HttpTestClient.race(() -> alice.cancel(mine),
				() -> owner.send("DELETE", "/api/sessions/" + session.getId(), null));

		// 취소가 먼저면 200 뒤 삭제 204, 삭제가 먼저면 취소는 404
		assertThat(responses.get(1).statusCode()).isEqualTo(204);
		assertThat(responses.get(0).statusCode()).isIn(200, 404);
		assertThat(jdbc.queryForObject("select count(*) from reservation_history where reservation_id in (?, ?)",
				Long.class, held.getId(), mine)).isZero();
		assertThat(jdbc.queryForObject("""
				select count(*) from reservation_history h left join reservation r on r.id = h.reservation_id
				where r.id is null
				""", Long.class)).isZero();
	}

	private List<String> historyOfSession(Long sessionId) {
		return jdbc.queryForList("""
				select coalesce(h.from_status, 'null') || '>' || h.to_status || ':' || h.reason
				from reservation_history h join reservation r on r.id = h.reservation_id
				where r.study_session_id = ? and r.account_id = ?
				order by h.id
				""", String.class, sessionId, aliceAccount.getId());
	}

	private StudySession newSession(int capacity) {
		return sessions.save(StudySession.create("이력 경합 회차", Instant.now().plus(2, ChronoUnit.DAYS), "테스트룸", capacity,
				Instant.now()));
	}

	private Account newAccount(String prefix) {
		String loginId = prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
		return accounts.save(Account.create(loginId, passwordEncoder.encode(PASSWORD), prefix, Role.PARTICIPANT, Instant.now()));
	}

	private static long idOf(String body) {
		return Long.parseLong(body.replaceAll("^\\{\"id\":(\\d+).*", "$1"));
	}

}
