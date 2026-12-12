package com.daumjari.reservation;

import java.time.Instant;
import java.util.Optional;

import org.springframework.stereotype.Component;
import com.daumjari.notification.Notifier;
import com.daumjari.usage.Metric;
import com.daumjari.usage.UsageCounter;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 가장 먼저 신청한 대기자를 확정한다. 호출한 취소 트랜잭션(회차 행 잠금 보유) 안에서만 동작하며,
 * 여기서 실패하면 취소도 함께 롤백된다.
 */
@Component
public class WaitlistPromoter {

	/** 대기에서 확정된 사람이 '참석할게요'를 누를 시간. 회차가 이보다 빨리 시작하면 기한 없이 확정한다. */
	public static final java.time.Duration ACCEPT_WINDOW = java.time.Duration.ofHours(2);

	private final ReservationRepository reservations;

	private final UsageCounter usage;

	private final Notifier notifier;

	private final ReservationHistoryRecorder history;

	public WaitlistPromoter(ReservationRepository reservations, UsageCounter usage, Notifier notifier,
			ReservationHistoryRecorder history) {
		this.reservations = reservations;
		this.usage = usage;
		this.notifier = notifier;
		this.history = history;
	}

	/**
	 * @param reason 승격 원인(취소·정원 증설·탈퇴)
	 * @param actorAccountId 승격을 일으킨 계정(취소한 사람·정원을 바꾼 관리자·탈퇴 처리자), 내부 기록용
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<Reservation> promoteNext(Long sessionId, HistoryReason reason, Long actorAccountId, Instant now) {
		Optional<Reservation> next = reservations.findFirstByStudySessionIdAndStatusOrderByIdAsc(sessionId,
				ReservationStatus.WAITING);
		next.ifPresent(r -> {
			r.promote();
			// 체험 회차는 흐름을 짧게 두려고 기한을 두지 않는다
			if (!r.getStudySession().isDemo() && r.getStudySession().getStartsAt().isAfter(now.plus(ACCEPT_WINDOW))) {
				r.requireAcceptance(now.plus(ACCEPT_WINDOW));
			}
			history.record(r.getId(), ReservationStatus.WAITING, ReservationStatus.CONFIRMED, reason, actorAccountId, now);
			usage.increment(Metric.RESERVATION_PROMOTED, r.getStudySession().isDemo());
			// 승격 알림도 같은 트랜잭션: 취소·정원 변경이 롤백되면 알림도 남지 않는다
			notifier.promoted(r.getId(), r.getAccount().getId(), sessionId);
		});
		return next;
	}

}
