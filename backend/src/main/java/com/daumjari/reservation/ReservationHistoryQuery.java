package com.daumjari.reservation;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * 신청 하나의 변경 이력을 화면용으로 읽는다. 처리자 계정 식별자는 읽지 않는다(내부 기록 전용).
 * 권한 확인은 부르는 쪽(본인 신청·관리 가능한 회차)이 먼저 한다.
 * 순서는 id(삽입 순서)로 정한다: 이력은 회차 행 잠금 아래에서 쓰이므로 id 순서가 실제 처리 순서와 같다.
 * occurred_at 은 요청이 시작될 때의 시각이라, 잠금을 기다린 요청은 앞선 요청보다 이른 값을 가질 수 있다.
 */
@Component
public class ReservationHistoryQuery {

	/** from 이 null 이면 신청 생성. */
	public record Event(Instant at, ReservationStatus from, ReservationStatus to, HistoryReason reason) {
	}

	/** 이력 도입 전 신청: 행에 남아 있는 신청·취소 시각만 (사유·처음 상태는 기록이 없다). */
	public record Legacy(Instant createdAt, Instant cancelledAt) {
	}

	/**
	 * recordedFromStart=false 면 이력 도입 전에 만든 신청이라 생성 이후 일부 변경이 빠져 있을 수 있다.
	 * legacy 는 그때만 있고, cancelledAt 은 취소가 이력에 없을 때만 채운다.
	 */
	public record HistoryView(Long reservationId, Long sessionId, String sessionTitle, ReservationStatus status,
			boolean recordedFromStart, Legacy legacy, List<Event> events) {
	}

	private record Head(Long id, Long sessionId, String title, ReservationStatus status, Instant createdAt,
			Instant cancelledAt) {
	}

	private final JdbcTemplate jdbc;

	public ReservationHistoryQuery(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	/** 본인 신청이면 이력, 아니면 비어 있음(존재를 드러내지 않는다). */
	public Optional<HistoryView> ofOwn(Long reservationId, Long accountId) {
		return head("r.id = ? and r.account_id = ?", reservationId, accountId).map(this::view);
	}

	/** 그 회차의 신청이면 이력, 아니면 비어 있음. 회차 관리 권한은 부르는 쪽이 확인한다. */
	public Optional<HistoryView> ofSession(Long sessionId, Long reservationId) {
		return head("r.id = ? and r.study_session_id = ?", reservationId, sessionId).map(this::view);
	}

	private Optional<Head> head(String where, Object... args) {
		return jdbc.query("""
				select r.id, r.study_session_id, s.title, r.status, r.created_at, r.cancelled_at
				from reservation r join study_session s on s.id = r.study_session_id
				where %s
				""".formatted(where), (rs, n) -> new Head(rs.getLong(1), rs.getLong(2), rs.getString(3),
				ReservationStatus.valueOf(rs.getString(4)), rs.getTimestamp(5).toInstant(),
				rs.getTimestamp(6) == null ? null : rs.getTimestamp(6).toInstant()), args)
			.stream()
			.findFirst();
	}

	private HistoryView view(Head head) {
		List<Event> events = jdbc.query("""
				select occurred_at, from_status, to_status, reason
				from reservation_history where reservation_id = ?
				order by id
				""", (rs, n) -> new Event(rs.getTimestamp(1).toInstant(),
				rs.getString(2) == null ? null : ReservationStatus.valueOf(rs.getString(2)),
				ReservationStatus.valueOf(rs.getString(3)), HistoryReason.valueOf(rs.getString(4))), head.id());
		boolean fromStart = events.stream().anyMatch(e -> e.from() == null);
		Legacy legacy = null;
		if (!fromStart) {
			boolean cancelRecorded = events.stream().anyMatch(e -> e.to() == ReservationStatus.CANCELLED);
			legacy = new Legacy(head.createdAt(), cancelRecorded ? null : head.cancelledAt());
		}
		return new HistoryView(head.id(), head.sessionId(), head.title(), head.status(), fromStart, legacy, events);
	}

}
