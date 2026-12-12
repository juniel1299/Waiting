package com.daumjari.reservation;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.daumjari.account.Account;
import com.daumjari.account.AccountRepository;
import com.daumjari.common.ApiException;
import com.daumjari.common.ErrorCode;
import com.daumjari.reservation.ReservationDtos.ReservationResponse;
import com.daumjari.reservation.ReservationDtos.ReserveResult;
import com.daumjari.studysession.StudySession;
import com.daumjari.studysession.StudySessionRepository;
import com.daumjari.usage.Metric;
import com.daumjari.usage.UsageCounter;

/**
 * 예약·대기·취소는 회차 행을 FOR UPDATE 로 잠근 뒤 같은 트랜잭션에서 잔여석·대기열을 판단하고 상태를 바꾼다.
 * 같은 회차의 요청은 직렬화되고, 다른 회차끼리는 서로 막지 않는다.
 */
@Service
public class ReservationService {

	private final ReservationRepository reservations;

	private final StudySessionRepository sessions;

	private final AccountRepository accounts;

	private final WaitlistPromoter promoter;

	private final UsageCounter usage;

	private final ReservationHistoryRecorder history;

	private final org.springframework.transaction.support.TransactionTemplate transaction;

	private final Clock clock;

	private final com.daumjari.club.ClubRoles clubRoles;

	/** 탈퇴 정리 결과: 취소한 신청 수, 함께 삭제한 본인 회차 수 (운영 조치 기록용). */
	public record Release(int cancelledReservations, int deletedSessions) {
	}

	public ReservationService(ReservationRepository reservations, StudySessionRepository sessions,
			AccountRepository accounts, WaitlistPromoter promoter, UsageCounter usage, ReservationHistoryRecorder history,
			Clock clock, com.daumjari.club.ClubRoles clubRoles,
			org.springframework.transaction.support.TransactionTemplate transaction) {
		this.transaction = transaction;
		this.clubRoles = clubRoles;
		this.usage = usage;
		this.history = history;
		this.reservations = reservations;
		this.sessions = sessions;
		this.accounts = accounts;
		this.promoter = promoter;
		this.clock = clock;
	}

	@Transactional
	public ReserveResult reserve(Long sessionId, Long accountId) {
		Instant now = Instant.now(clock);
		Account account = lockActiveAccount(accountId);
		StudySession session = lockOpenSession(sessionId, now);
		requireVisible(session, account);
		Optional<Reservation> existing = activeOf(sessionId, accountId);
		if (existing.isPresent()) {
			return new ReserveResult(toResponse(existing.get()), false);
		}
		// 대기자가 있으면 빈자리가 보여도 대기자 몫이다
		if (seatsTaken(session) || hasWaiters(sessionId)) {
			throw new ApiException(ErrorCode.SESSION_FULL);
		}
		Reservation saved = reservations
			.save(Reservation.confirm(session, account, now));
		usage.increment(Metric.RESERVATION_CONFIRMED, session.isDemo());
		history.record(saved.getId(), null, ReservationStatus.CONFIRMED, HistoryReason.RESERVED, accountId, now);
		return new ReserveResult(toResponse(saved), true);
	}

	/** 마감(또는 대기자가 있는) 회차에만 대기를 받는다. 재신청은 새 행이라 맨 뒤로 간다. */
	@Transactional
	public ReserveResult waitlist(Long sessionId, Long accountId) {
		Instant now = Instant.now(clock);
		Account account = lockActiveAccount(accountId);
		StudySession session = lockOpenSession(sessionId, now);
		requireVisible(session, account);
		Optional<Reservation> existing = activeOf(sessionId, accountId);
		if (existing.isPresent()) {
			return new ReserveResult(toResponse(existing.get()), false);
		}
		if (!seatsTaken(session) && !hasWaiters(sessionId)) {
			throw new ApiException(ErrorCode.SEATS_AVAILABLE);
		}
		Reservation saved = reservations
			.save(Reservation.waitlist(session, account, now));
		usage.increment(Metric.WAITLIST_JOINED, session.isDemo());
		history.record(saved.getId(), null, ReservationStatus.WAITING, HistoryReason.WAITLISTED, accountId, now);
		return new ReserveResult(toResponse(saved), true);
	}

	/** 대기에서 확정된 신청의 참석 수락. 본인 확정 신청만 (기한이 없거나 이미 수락했으면 그대로 돌려준다). */
	@Transactional
	public ReservationResponse accept(Long reservationId, Long accountId) {
		Reservation reservation = reservations.findByIdAndAccountIdForUpdate(reservationId, accountId)
			.orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
		if (reservation.getStatus() != ReservationStatus.CONFIRMED) {
			throw new ApiException(ErrorCode.RESERVATION_NOT_CONFIRMED);
		}
		reservation.accept();
		return toResponse(reservation);
	}

	/**
	 * 수락 기한이 지난 확정 신청을 취소하고 다음 대기자를 확정한다. 1분마다, 신청마다 따로 커밋한다.
	 * 잠근 뒤 기한을 다시 확인하므로 같은 순간의 수락과 겹쳐도 수락이 이기면 취소하지 않는다.
	 */
	@org.springframework.scheduling.annotation.Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
	public int expireOverdueAcceptances() {
		Instant now = Instant.now(clock);
		int expired = 0;
		for (Reservation overdue : reservations.findByStatusAndAcceptByLessThanEqual(ReservationStatus.CONFIRMED, now)) {
			Long sessionId = overdue.getStudySession().getId();
			Long accountId = overdue.getAccount().getId();
			Boolean done = transaction.execute(tx -> expireOne(overdue.getId(), sessionId, accountId, now));
			expired += Boolean.TRUE.equals(done) ? 1 : 0;
		}
		return expired;
	}

	private boolean expireOne(Long reservationId, Long sessionId, Long accountId, Instant now) {
		// 잠금 순서: 회차 → 신청 (취소·예약과 같다)
		StudySession session = sessions.findByIdForUpdate(sessionId).orElse(null);
		Reservation reservation = reservations.findByIdAndAccountIdForUpdate(reservationId, accountId).orElse(null);
		if (session == null || reservation == null || reservation.getStatus() != ReservationStatus.CONFIRMED
				|| reservation.getAcceptBy() == null || reservation.getAcceptBy().isAfter(now)) {
			return false;
		}
		usage.increment(Metric.RESERVATION_CANCELLED, session.isDemo());
		history.record(reservationId, ReservationStatus.CONFIRMED, ReservationStatus.CANCELLED, HistoryReason.CANCELLED_ACCEPT_EXPIRED,
				null, now);
		reservation.cancel(now);
		promoter.promoteNext(sessionId, HistoryReason.PROMOTED_AFTER_CANCEL, null, now);
		return true;
	}

	@Transactional
	public ReservationResponse cancel(Long reservationId, Long accountId) {
		Instant now = Instant.now(clock);
		Long sessionId = reservations.findSessionIdByIdAndAccountId(reservationId, accountId)
			.orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
		// 잠금 순서: 회차 → 신청 (예약·대기와 같은 순서로 교착 방지)
		StudySession session = lockOpenSession(sessionId, now);
		Reservation reservation = reservations.findByIdAndAccountIdForUpdate(reservationId, accountId)
			.orElseThrow(() -> new ApiException(ErrorCode.RESERVATION_NOT_FOUND));
		ReservationStatus before = reservation.getStatus();
		boolean freesASeat = before == ReservationStatus.CONFIRMED;
		if (reservation.isActive()) {
			usage.increment(Metric.RESERVATION_CANCELLED, session.isDemo());
			// 상태가 실제로 바뀔 때만 이력 (반복 취소는 아무것도 남기지 않는다)
			history.record(reservationId, before, ReservationStatus.CANCELLED, HistoryReason.CANCELLED_BY_SELF, accountId, now);
		}
		reservation.cancel(now);
		if (freesASeat) {
			// 같은 트랜잭션·같은 회차 잠금 아래에서 승격한다. 실패하면 이 취소(와 이력)도 롤백된다.
			promoter.promoteNext(sessionId, HistoryReason.PROMOTED_AFTER_CANCEL, accountId, now);
		}
		return toResponse(reservation);
	}

	/**
	 * 탈퇴하는 계정의 신청 정리. 호출한 탈퇴 트랜잭션(계정 행 잠금 보유) 안에서만 동작하고, 여기서 실패하면 탈퇴도 롤백된다.
	 * 회차를 id 순으로 하나씩 잠근 뒤: 시작 전 확정은 취소하고 기존 승격 로직으로 대기자를 확정, 대기는 모두 취소,
	 * 시작된 회차의 확정은 참가 기록으로 남긴다.
	 */
	/** @param actorAccountId 탈퇴를 처리하는 계정(본인 탈퇴면 본인, 강제탈퇴면 운영자). 이력의 내부 처리자 기록용. */
	@Transactional(propagation = Propagation.MANDATORY)
	public Release releaseAllOf(Long accountId, Long actorAccountId, Instant now) {
		int cancelled = 0;
		int deleted = 0;
		// 본인이 만든 회차는 신청째 삭제하고(승격 없음), 다른 회차의 신청은 정리한다. 회차 id 순으로 하나씩 잠가 교착을 막는다.
		java.util.SortedSet<Long> owned = new java.util.TreeSet<>(sessions.findIdsByCreatorAccountId(accountId));
		java.util.SortedSet<Long> all = new java.util.TreeSet<>(owned);
		all.addAll(reservations.findActiveSessionIdsByAccountId(accountId));
		for (Long sessionId : all) {
			StudySession session = sessions.findByIdForUpdate(sessionId)
				.orElseThrow(() -> new ApiException(ErrorCode.SESSION_NOT_FOUND));
			if (owned.contains(sessionId)) {
				sessions.deleteRowById(sessionId);
				usage.increment(Metric.SESSION_DELETED, false);
				deleted++;
				continue;
			}
			Optional<Reservation> active = activeOf(sessionId, accountId);
			if (active.isEmpty()) {
				continue;
			}
			Reservation reservation = active.get();
			boolean confirmed = reservation.getStatus() == ReservationStatus.CONFIRMED;
			if (confirmed && session.hasStarted(now)) {
				continue;
			}
			usage.increment(Metric.RESERVATION_CANCELLED, session.isDemo());
			history.record(reservation.getId(), reservation.getStatus(), ReservationStatus.CANCELLED,
					HistoryReason.CANCELLED_BY_WITHDRAWAL, actorAccountId, now);
			reservation.cancel(now);
			cancelled++;
			if (confirmed) {
				promoter.promoteNext(sessionId, HistoryReason.PROMOTED_AFTER_WITHDRAWAL, actorAccountId, now);
			}
		}
		return new Release(cancelled, deleted);
	}

	@Transactional(readOnly = true)
	public List<ReservationResponse> mine(Long accountId) {
		return reservations.findWithSessionByAccountId(accountId).stream().map(this::toResponse).toList();
	}

	private StudySession lockOpenSession(Long sessionId, Instant now) {
		StudySession session = sessions.findByIdForUpdate(sessionId)
			.orElseThrow(() -> new ApiException(ErrorCode.SESSION_NOT_FOUND));
		if (session.hasStarted(now)) {
			throw new ApiException(ErrorCode.SESSION_STARTED);
		}
		return session;
	}

	/** 탈퇴와 겹친 요청: 탈퇴가 먼저 커밋됐으면 여기서 막혀 탈퇴된 계정에 새 신청이 생기지 않는다. */
	private Account lockActiveAccount(Long accountId) {
		return accounts.findByIdForShare(accountId)
			.filter(account -> !account.isDeleted())
			.orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
	}

	/** 일반 계정은 일반 회차만, 데모 방문자는 자기 체험 회차만. 아니면 존재를 드러내지 않고 404. */
	/** 보이는 회차인지, 모임 회차면 지금 그 모임 회원인지 (모임 회원 행을 공유 잠금해 내보내기·탈퇴와 겹치지 않게). */
	private void requireVisible(StudySession session, Account account) {
		if (!session.isVisibleTo(account.getDemoTrialId())) {
			throw new ApiException(ErrorCode.SESSION_NOT_FOUND);
		}
		if (session.getClubId() != null && clubRoles.role(session.getClubId(), account.getId(), true) == null) {
			throw new ApiException(ErrorCode.CLUB_MEMBERS_ONLY_RESERVATION);
		}
	}

	private Optional<Reservation> activeOf(Long sessionId, Long accountId) {
		return reservations.findByStudySessionIdAndAccountIdAndStatusNot(sessionId, accountId,
				ReservationStatus.CANCELLED);
	}

	private boolean seatsTaken(StudySession session) {
		return reservations.countByStudySessionIdAndStatus(session.getId(),
				ReservationStatus.CONFIRMED) >= session.getCapacity();
	}

	private boolean hasWaiters(Long sessionId) {
		return reservations.countByStudySessionIdAndStatus(sessionId, ReservationStatus.WAITING) > 0;
	}

	private ReservationResponse toResponse(Reservation reservation) {
		return ReservationResponse.from(reservation, reservations.waitingPositionOf(reservation));
	}

}
