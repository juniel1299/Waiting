package com.daumjari.reservation;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 본인의 확정 신청을 캘린더 파일(iCalendar, RFC 5545)로 만든다. 회차에 끝 시각이 없으므로 DTEND 는 넣지 않는다.
 */
@Component
public class ReservationCalendar {

	private static final DateTimeFormatter UTC_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);

	/** RFC 5545: 한 줄은 75옥텟을 넘지 않게 접는다. */
	private static final int MAX_LINE_OCTETS = 75;

	private final JdbcTemplate jdbc;

	private final Clock clock;

	public ReservationCalendar(JdbcTemplate jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public Optional<String> ofOwnConfirmed(Long reservationId, Long accountId) {
		return jdbc.query("""
				select s.title, s.starts_at, s.location
				from reservation r join study_session s on s.id = r.study_session_id
				where r.id = ? and r.account_id = ? and r.status = 'CONFIRMED'
				""", (rs, n) -> ics(reservationId, rs.getString(1), rs.getTimestamp(2).toInstant(), rs.getString(3)),
				reservationId, accountId).stream().findFirst();
	}

	private String ics(Long reservationId, String title, Instant startsAt, String location) {
		StringBuilder out = new StringBuilder();
		for (String line : new String[] { "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//daumjari//reservation//KO",
				"CALSCALE:GREGORIAN", "METHOD:PUBLISH", "BEGIN:VEVENT", "UID:reservation-" + reservationId + "@daumjari",
				"DTSTAMP:" + UTC_STAMP.format(Instant.now(clock)), "DTSTART:" + UTC_STAMP.format(startsAt),
				"SUMMARY:" + escape(title), "LOCATION:" + escape(location), "END:VEVENT", "END:VCALENDAR" }) {
			out.append(fold(line)).append("\r\n");
		}
		return out.toString();
	}

	/** 글자 값의 \ ; , 줄바꿈을 RFC 5545 규칙대로 바꾼다. */
	static String escape(String text) {
		return text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r\n", "\\n").replace("\n", "\\n")
			.replace("\r", "\\n");
	}

	/** 75옥텟을 넘는 줄을 글자 중간이 잘리지 않게 CRLF + 공백으로 접는다. */
	static String fold(String line) {
		StringBuilder out = new StringBuilder();
		int octets = 0;
		for (int i = 0; i < line.length();) {
			int cp = line.codePointAt(i);
			String ch = new String(Character.toChars(cp));
			int size = ch.getBytes(StandardCharsets.UTF_8).length;
			if (octets + size > MAX_LINE_OCTETS) {
				out.append("\r\n ");
				octets = 1;
			}
			out.append(ch);
			octets += size;
			i += Character.charCount(cp);
		}
		return out.toString();
	}

}
