package com.daumjari.demo;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** demo_trial 테이블 접근. */
@Component
public class DemoTrials {

	/** 회차 응답에 붙는 체험 정보. */
	public record DemoInfo(Instant expiresAt, boolean sampleReservationActive) {
	}

	/** 지정 샘플 예약과 그 예약의 계정. */
	public record Sample(long reservationId, long accountId) {
	}

	private final JdbcTemplate jdbc;

	public DemoTrials(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public long create(Instant now, Instant expiresAt) {
		return jdbc.queryForObject(
				"insert into demo_trial (created_at, expires_at) values (?, ?) returning id", Long.class, utc(now),
				utc(expiresAt));
	}

	public void designateSample(long trialId, long reservationId) {
		jdbc.update("update demo_trial set sample_reservation_id = ? where id = ?", reservationId, trialId);
	}

	public boolean isActive(long trialId, Instant now) {
		return Boolean.TRUE.equals(jdbc.queryForObject(
				"select exists (select 1 from demo_trial where id = ? and expires_at > ?)", Boolean.class, trialId,
				utc(now)));
	}

	public Optional<DemoInfo> info(long trialId) {
		List<DemoInfo> rows = jdbc.query("""
				select t.expires_at, coalesce(r.status = 'CONFIRMED', false)
				from demo_trial t left join reservation r on r.id = t.sample_reservation_id
				where t.id = ?
				""", (rs, n) -> new DemoInfo(rs.getObject(1, OffsetDateTime.class).toInstant(), rs.getBoolean(2)),
				trialId);
		return rows.stream().findFirst();
	}

	public Optional<Sample> sample(long trialId) {
		List<Sample> rows = jdbc.query("""
				select r.id, r.account_id from demo_trial t join reservation r on r.id = t.sample_reservation_id
				where t.id = ?
				""", (rs, n) -> new Sample(rs.getLong(1), rs.getLong(2)), trialId);
		return rows.stream().findFirst();
	}

	/** 만료 체험의 예약·회차·계정·체험을 지운다. 여러 인스턴스가 동시에 돌아도 같은 결과다. */
	public int purgeExpired(Instant now) {
		OffsetDateTime cutoff = utc(now);
		String expired = "select id from demo_trial where expires_at <= ?";
		jdbc.update("delete from reservation where study_session_id in (select id from study_session where demo_trial_id in ("
				+ expired + ")) or account_id in (select id from account where demo_trial_id in (" + expired + "))",
				cutoff, cutoff);
		jdbc.update("delete from study_session where demo_trial_id in (" + expired + ")", cutoff);
		// 체험 모임(회원·채팅·글은 모임과 함께 지워진다)은 계정보다 먼저 지운다 (모임 생성자가 체험 계정)
		jdbc.update("delete from club where demo_trial_id in (" + expired + ")", cutoff);
		jdbc.update("delete from account where demo_trial_id in (" + expired + ")", cutoff);
		return jdbc.update("delete from demo_trial where expires_at <= ?", cutoff);
	}

	/**
	 * 체험 모임: 샘플 참가자 1이 만든 승인된 모임에 샘플 2명과 방문자가 회원으로 있고, 샘플 채팅 2개가 있다.
	 * 닉네임은 계정 id 를 붙여 유일하게 한다 (채팅·글 작성자 표시용).
	 */
	public long createClub(long trialId, long visitorId, List<Long> sampleIds, Instant now) {
		OffsetDateTime at = utc(now);
		jdbc.update("update account set nickname = ? || id where id = ?", "체험 방문자", visitorId);
		for (int i = 0; i < sampleIds.size(); i++) {
			jdbc.update("update account set nickname = ? || id where id = ?", "샘플" + (i + 1) + "_", sampleIds.get(i));
		}
		long clubId = jdbc.queryForObject("""
				insert into club (name, intro, place, mode, status, creator_account_id, created_at, submitted_at, decided_at, demo_trial_id)
				values ('체험 모임 · 함께 공부해요', '데모 체험용 모임이에요. 채팅을 보내 보세요. 체험이 끝나면 모임과 대화가 함께 지워져요.',
				        '온라인', 'ONLINE', 'APPROVED', ?, ?, ?, ?, ?) returning id
				""", Long.class, sampleIds.get(0), at, at, at, trialId);
		jdbc.update("insert into club_member (club_id, account_id, role, joined_at) values (?, ?, 'MANAGER', ?)", clubId,
				sampleIds.get(0), at);
		for (long member : List.of(sampleIds.get(1), visitorId)) {
			jdbc.update("insert into club_member (club_id, account_id, role, joined_at) values (?, ?, 'MEMBER', ?)", clubId,
					member, at);
		}
		String[] lines = { "체험 모임에 오신 걸 환영해요!", "이번 주 스터디는 온라인으로 해요. 인사 남겨 주세요." };
		for (int i = 0; i < lines.length; i++) {
			jdbc.update("""
					insert into club_chat_message (club_id, author_account_id, body, seq, created_at)
					values (?, ?, ?, nextval('club_chat_seq'), ?)
					""", clubId, sampleIds.get(i), lines[i], at);
		}
		return clubId;
	}

	private static OffsetDateTime utc(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

}
