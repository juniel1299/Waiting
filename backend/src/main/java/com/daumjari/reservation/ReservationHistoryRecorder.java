package com.daumjari.reservation;

import java.sql.Timestamp;
import java.time.Instant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 상태 변경과 같은 트랜잭션에서만 이력을 쓴다(MANDATORY). 상태 변경이 롤백되면 이력도 함께 사라진다.
 * 호출하는 쪽은 상태가 실제로 바뀐 경우에만 부른다(기존 신청 반환·반복 취소는 부르지 않는다).
 */
@Component
public class ReservationHistoryRecorder {

	private final JdbcTemplate jdbc;

	public ReservationHistoryRecorder(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	public void record(Long reservationId, ReservationStatus from, ReservationStatus to, HistoryReason reason,
			Long actorAccountId, Instant at) {
		jdbc.update("""
				insert into reservation_history (reservation_id, from_status, to_status, reason, actor_account_id, occurred_at)
				values (?, ?, ?, ?, ?, ?)
				""", reservationId, from == null ? null : from.name(), to.name(), reason.name(), actorAccountId,
				Timestamp.from(at));
	}

}
