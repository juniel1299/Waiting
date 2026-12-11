package com.daumjari.notification;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 알림을 남긴다. 언제나 알림을 일으킨 변경(승격·글·댓글 저장)과 같은 트랜잭션 안에서만 동작하므로,
 * 그 변경이 롤백되면 알림도 남지 않는다. 같은 사건은 event_key 유니크로 한 번만 남는다 (재시도·반복 요청에도).
 */
@Component
public class Notifier {

	private static final String INSERT = """
			insert into notification (recipient_account_id, type, actor_account_id, session_id, post_id, comment_id,
			                          club_id, event_key, created_at)
			values (:recipient, :type, :actor, :session, :post, :comment, :club, :key, :now)
			on conflict (event_key) do nothing
			""";

	/** 회차 전날 알림을 보내기 시작하는 시점: 시작 24시간 전. */
	private static final Duration REMIND_BEFORE = Duration.ofHours(24);

	private final NamedParameterJdbcTemplate jdbc;

	private final Clock clock;

	public Notifier(NamedParameterJdbcTemplate jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	/** 대기자가 확정됐다 (취소·정원 증가). 신청 하나는 한 번만 승격되므로 신청 id 가 사건 열쇠다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void promoted(Long reservationId, Long accountId, Long sessionId) {
		jdbc.update(INSERT, params(accountId, "PROMOTED", null, "PROMOTED:" + reservationId).addValue("session", sessionId));
	}

	/**
	 * 글(commentId 가 null) 또는 댓글·답글에서 새로 멘션된 사람들. 자기 자신은 알리지 않는다.
	 * 멘션 동기화가 돌려준 '새로 추가된' 계정만 넘기므로 수정할 때 기존 멘션에게는 다시 알리지 않는다.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public void mentioned(Long postId, Long commentId, Collection<Long> recipients, Long actorId) {
		String source = commentId == null ? "post:" + postId : "comment:" + commentId;
		for (Long recipient : recipients) {
			if (recipient.equals(actorId)) {
				continue;
			}
			jdbc.update(INSERT, params(recipient, "MENTION", actorId, "MENTION:" + source + ":" + recipient)
				.addValue("post", postId)
				.addValue("comment", commentId));
		}
	}

	/** 모임 신청 승인·반려 결과를 신청자에게. 결정 뒤 version 이 사건 열쇠라 반려 뒤 재신청의 다음 결정도 따로 알린다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void clubDecided(Long clubId, Long creatorId, boolean approved, long version) {
		String type = approved ? "CLUB_APPROVED" : "CLUB_REJECTED";
		jdbc.update(INSERT, params(creatorId, type, null, type + ":" + clubId + ":" + version).addValue("club", clubId));
	}

	/** 개선사항 상태가 바뀌면 작성자에게. 바뀐 뒤 version 이 사건 열쇠다. 작성자 본인이 바꾼 경우는 알리지 않는다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void feedbackStatusChanged(Long feedbackId, Long authorId, Long actorId, long version) {
		if (authorId.equals(actorId)) {
			return;
		}
		jdbc.update("""
				insert into notification (recipient_account_id, type, actor_account_id, feedback_id, event_key, created_at)
				values (:recipient, 'FEEDBACK_STATUS', null, :feedback, :key, :now)
				on conflict (event_key) do nothing
				""", params(authorId, "FEEDBACK_STATUS", null, "FEEDBACK_STATUS:" + feedbackId + ":" + version)
			.addValue("feedback", feedbackId));
	}

	/** 모임 회차가 열렸다: 연 사람을 뺀 모임 회원 모두에게. 첫 회차 id 가 사건 열쇠라 반복 회차도 한 번만 알린다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void clubSessionOpened(Long clubId, Long sessionId, Long actorId) {
		jdbc.update("""
				insert into notification (recipient_account_id, type, actor_account_id, session_id, event_key, created_at)
				select m.account_id, 'CLUB_SESSION', :actor, :session, 'CLUB_SESSION:' || :session || ':' || m.account_id, :now
				from club_member m where m.club_id = :club and m.account_id <> :actor
				on conflict (event_key) do nothing
				""", params(null, "CLUB_SESSION", actorId, null).addValue("session", sessionId).addValue("club", clubId));
	}

	/** 탈퇴: 계정 행은 익명화되어 남으므로 받은 알림은 여기서 지운다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void forgetRecipient(Long accountId) {
		jdbc.update("delete from notification where recipient_account_id = :id", new MapSqlParameterSource("id", accountId));
	}

	private MapSqlParameterSource params(Long recipient, String type, Long actor, String key) {
		return new MapSqlParameterSource("recipient", recipient).addValue("type", type)
			.addValue("actor", actor)
			.addValue("session", null)
			.addValue("post", null)
			.addValue("comment", null)
			.addValue("club", null)
			.addValue("key", key)
			.addValue("now", Instant.now(clock).atOffset(ZoneOffset.UTC));
	}

	/**
	 * 시작 24시간 안에 든(아직 시작 전) 회차의 확정자에게 전날 알림, 10분마다. 체험 회차는 빼고, 신청마다 한 번만 남는다.
	 * 확정이 시작 직전에 됐으면 다음 실행 때 바로 알린다.
	 */
	@Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT2M")
	public void remindUpcomingSessions() {
		remindUpcoming(Instant.now(clock));
	}

	/** 전날 알림 한 번 실행 (예약 작업과 테스트가 함께 쓴다). 여러 인스턴스가 함께 돌아도 event_key 로 한 번만 남는다. */
	public int remindUpcoming(Instant now) {
		return jdbc.update("""
				insert into notification (recipient_account_id, type, session_id, event_key, created_at)
				select r.account_id, 'SESSION_REMINDER', s.id, 'REMINDER:' || r.id, :now
				from reservation r join study_session s on s.id = r.study_session_id
				where r.status = 'CONFIRMED' and s.demo_trial_id is null
				  and s.starts_at > :now and s.starts_at <= :until
				on conflict (event_key) do nothing
				""", new MapSqlParameterSource("now", now.atOffset(ZoneOffset.UTC))
				.addValue("until", now.plus(REMIND_BEFORE).atOffset(ZoneOffset.UTC)));
	}

}
