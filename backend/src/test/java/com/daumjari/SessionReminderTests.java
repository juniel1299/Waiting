package com.daumjari;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.daumjari.account.Account;
import com.daumjari.account.Role;
import com.daumjari.notification.Notifier;
import com.daumjari.reservation.Reservation;
import com.daumjari.studysession.StudySession;

/**
 * 회차 전날 알림: 시작 24시간 안에 든 회차의 확정자에게만 한 번 알린다(대기자·먼 회차 제외, 반복 실행에도 한 번).
 * 캘린더 파일(.ics): 본인의 확정 신청만 내려받고, 남의 신청·취소한 신청은 404.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class SessionReminderTests extends ApiTestSupport {

	@Autowired
	JdbcTemplate jdbc;

	@Autowired
	Notifier notifier;

	@Test
	void confirmedParticipantsAreRemindedOnceWithinADayOfTheStart() throws Exception {
		Instant now = Instant.now();
		Account confirmed = newAccount("rm-confirmed", Role.PARTICIPANT);
		Account waiting = newAccount("rm-waiting", Role.PARTICIPANT);
		StudySession soon = newSession("내일 회차", now.plus(12, ChronoUnit.HOURS), 1);
		StudySession later = newSession("먼 회차", now.plus(3, ChronoUnit.DAYS), 5);
		confirmDirectly(soon, confirmed);
		confirmDirectly(later, confirmed);
		MockHttpSession waitingSession = login(waiting);
		mockMvc.perform(withXsrf(post("/api/sessions/{id}/waitlist", soon.getId()), waitingSession))
			.andExpect(status().isCreated());

		notifier.remindUpcoming(now);
		notifier.remindUpcoming(now.plus(10, ChronoUnit.MINUTES));

		assertThat(reminders(confirmed)).isEqualTo(1);
		assertThat(reminders(waiting)).isZero();
		assertThat(jdbc.queryForObject("select session_id from notification where recipient_account_id = ? and type = 'SESSION_REMINDER'",
				Long.class, confirmed.getId())).isEqualTo(soon.getId());
		mockMvc.perform(get("/api/me/notifications").session(login(confirmed)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.items[0].type").value("SESSION_REMINDER"))
			.andExpect(jsonPath("$.items[0].sessionTitle").value("내일 회차"));
	}

	@Test
	void startedSessionsAndDemoSessionsAreNotReminded() throws Exception {
		Instant now = Instant.now();
		Account account = newAccount("rm-past", Role.PARTICIPANT);
		StudySession started = newSession("이미 시작", now.minus(1, ChronoUnit.HOURS), 3);
		StudySession demo = newSession("체험 회차", now.plus(2, ChronoUnit.HOURS), 3);
		long trial = jdbc.queryForObject("insert into demo_trial (created_at, expires_at) values (now(), now() + interval '30 minutes') returning id", Long.class);
		jdbc.update("update study_session set demo_trial_id = ? where id = ?", trial, demo.getId());
		confirmDirectly(started, account);
		confirmDirectly(demo, account);

		notifier.remindUpcoming(now);

		assertThat(reminders(account)).isZero();
	}

	@Test
	void ownerDownloadsACalendarFileForAConfirmedReservation() throws Exception {
		Instant startsAt = Instant.parse("2027-01-15T10:30:00Z");
		Account owner = newAccount("ics-owner", Role.PARTICIPANT);
		StudySession session = newSession("알고리즘, 1회; 기초", startsAt, 3);
		Reservation reservation = confirmDirectly(session, owner);

		byte[] body = mockMvc.perform(get("/api/reservations/{id}/calendar.ics", reservation.getId()).session(login(owner)))
			.andExpect(status().isOk())
			.andExpect(header().string("Content-Type", "text/calendar;charset=UTF-8"))
			.andExpect(header().string("Content-Disposition", "attachment; filename=\"daumjari-" + reservation.getId() + ".ics\""))
			.andReturn().getResponse().getContentAsByteArray();
		String ics = new String(body, StandardCharsets.UTF_8);

		assertThat(ics).startsWith("BEGIN:VCALENDAR\r\n").endsWith("END:VCALENDAR\r\n");
		assertThat(ics).contains("UID:reservation-" + reservation.getId() + "@daumjari\r\n",
				"DTSTART:20270115T103000Z\r\n", "SUMMARY:알고리즘\\, 1회\\; 기초\r\n", "LOCATION:테스트룸\r\n");
	}

	@Test
	void longLinesAreFoldedWithoutSplittingACharacter() throws Exception {
		Account owner = newAccount("ics-long", Role.PARTICIPANT);
		String title = "가나다라마바사아자차카타파하".repeat(5);
		Reservation reservation = confirmDirectly(newSession(title, Instant.now().plus(2, ChronoUnit.DAYS), 3), owner);

		String ics = mockMvc.perform(get("/api/reservations/{id}/calendar.ics", reservation.getId()).session(login(owner)))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

		assertThat(ics.split("\r\n")).allSatisfy(line -> assertThat(line.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(75));
		assertThat(ics.replace("\r\n ", "")).contains("SUMMARY:" + title + "\r\n");
	}

	@Test
	void othersAndCancelledReservationsHaveNoCalendarFile() throws Exception {
		Account owner = newAccount("ics-own", Role.PARTICIPANT);
		Account other = newAccount("ics-other", Role.PARTICIPANT);
		StudySession session = newSession("남의 회차", Instant.now().plus(2, ChronoUnit.DAYS), 3);
		Reservation reservation = confirmDirectly(session, owner);
		String path = "/api/reservations/{id}/calendar.ics";

		mockMvc.perform(get(path, reservation.getId())).andExpect(status().isUnauthorized());
		mockMvc.perform(get(path, reservation.getId()).session(login(other))).andExpect(status().isNotFound());
		jdbc.update("update reservation set status = 'CANCELLED', cancelled_at = now() where id = ?", reservation.getId());
		mockMvc.perform(get(path, reservation.getId()).session(login(owner))).andExpect(status().isNotFound());
	}

	private int reminders(Account account) {
		return jdbc.queryForObject("select count(*) from notification where recipient_account_id = ? and type = 'SESSION_REMINDER'",
				Integer.class, account.getId());
	}

}
