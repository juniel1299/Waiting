package com.daumjari.review;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.daumjari.auth.SessionUser;
import com.daumjari.board.Mentions;
import com.daumjari.common.ApiException;
import com.daumjari.common.ErrorCode;

/** 회차 후기. 쓰기는 시작한 회차의 출석 참가자만 한 번, 읽기는 누구나 (체험 회차에는 후기가 없다). */
@Service
public class SessionReviewService {

	public record Review(Long id, int rating, String body, String authorLabel, Instant createdAt, boolean mine) {
	}

	public record Reviews(List<Review> items, long count, Double average, boolean canWrite) {
	}

	/** 이 회차에 출석으로 표시된 확정 신청이 있고 회차가 시작했다. */
	private static final String ATTENDED = """
			exists (select 1 from reservation r join study_session s on s.id = r.study_session_id
			        where s.id = :session and r.account_id = :me and r.status = 'CONFIRMED' and r.attendance = 'PRESENT'
			          and s.starts_at <= :now and s.demo_trial_id is null)
			""";

	private static final String CAN_WRITE = ATTENDED
			+ " and not exists (select 1 from session_review v where v.study_session_id = :session and v.account_id = :me)";

	private final NamedParameterJdbcTemplate jdbc;

	private final Clock clock;

	public SessionReviewService(NamedParameterJdbcTemplate jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public Reviews list(Long sessionId, SessionUser viewer) {
		requireReviewable(sessionId);
		MapSqlParameterSource params = params(sessionId, viewer);
		List<Review> items = jdbc.query("""
				select v.id, v.rating, v.body, v.created_at, v.account_id = :me as mine, %s as author_label
				from session_review v join account a on a.id = v.account_id
				where v.study_session_id = :session order by v.created_at desc, v.id desc
				""".formatted(Mentions.labelSql("a")), params, SessionReviewService::row);
		Double average = items.isEmpty() ? null
				: Math.round(items.stream().mapToInt(Review::rating).average().orElse(0) * 10) / 10.0;
		boolean canWrite = Boolean.TRUE.equals(jdbc.queryForObject("select " + CAN_WRITE, params, Boolean.class));
		return new Reviews(items, items.size(), average, canWrite);
	}

	@Transactional
	public Review write(Long sessionId, int rating, String body, SessionUser user) {
		requireReviewable(sessionId);
		MapSqlParameterSource params = params(sessionId, user).addValue("rating", rating).addValue("body", body.strip());
		if (!Boolean.TRUE.equals(jdbc.queryForObject("select " + ATTENDED, params, Boolean.class))) {
			throw new ApiException(ErrorCode.REVIEW_NOT_ALLOWED);
		}
		// 같은 회차에 두 번 보내도(동시 요청 포함) 유일 제약으로 하나만 남는다
		List<Long> inserted = jdbc.queryForList("""
				insert into session_review (study_session_id, account_id, rating, body, created_at)
				values (:session, :me, :rating, :body, :now)
				on conflict (study_session_id, account_id) do nothing returning id
				""", params, Long.class);
		if (inserted.isEmpty()) {
			throw new ApiException(ErrorCode.REVIEW_EXISTS);
		}
		return jdbc.queryForObject("""
				select v.id, v.rating, v.body, v.created_at, true as mine, %s as author_label
				from session_review v join account a on a.id = v.account_id where v.id = :id
				""".formatted(Mentions.labelSql("a")), new MapSqlParameterSource("id", inserted.get(0)), SessionReviewService::row);
	}

	private void requireReviewable(Long sessionId) {
		if (!Boolean.TRUE.equals(jdbc.queryForObject(
				"select exists (select 1 from study_session where id = :session and demo_trial_id is null)",
				new MapSqlParameterSource("session", sessionId), Boolean.class))) {
			throw new ApiException(ErrorCode.SESSION_NOT_FOUND);
		}
	}

	private MapSqlParameterSource params(Long sessionId, SessionUser user) {
		return new MapSqlParameterSource("session", sessionId).addValue("me", user.id())
			.addValue("now", Instant.now(clock).atOffset(ZoneOffset.UTC));
	}

	private static Review row(ResultSet rs, int n) throws SQLException {
		return new Review(rs.getLong("id"), rs.getInt("rating"), rs.getString("body"), rs.getString("author_label"),
				rs.getTimestamp("created_at").toInstant(), rs.getBoolean("mine"));
	}

}
