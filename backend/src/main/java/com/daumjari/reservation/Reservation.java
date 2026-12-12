package com.daumjari.reservation;

import java.time.Instant;

import com.daumjari.account.Account;
import com.daumjari.studysession.StudySession;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "reservation")
public class Reservation {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "study_session_id", nullable = false)
	private StudySession studySession;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "account_id", nullable = false)
	private Account account;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private ReservationStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "cancelled_at")
	private Instant cancelledAt;

	@Enumerated(EnumType.STRING)
	@Column(length = 10)
	private Attendance attendance;

	/** 대기에서 확정된 뒤 수락해야 하는 시각 (null 이면 기한 없음·이미 수락). */
	@Column(name = "accept_by")
	private Instant acceptBy;

	protected Reservation() {
	}

	public static Reservation confirm(StudySession studySession, Account account, Instant now) {
		Reservation reservation = new Reservation();
		reservation.studySession = studySession;
		reservation.account = account;
		reservation.status = ReservationStatus.CONFIRMED;
		reservation.createdAt = now;
		return reservation;
	}

	public static Reservation waitlist(StudySession studySession, Account account, Instant now) {
		Reservation reservation = confirm(studySession, account, now);
		reservation.status = ReservationStatus.WAITING;
		return reservation;
	}

	public Instant getAcceptBy() {
		return acceptBy;
	}

	/** 승격 직후: 이 시각까지 수락해야 한다. */
	public void requireAcceptance(Instant deadline) {
		acceptBy = deadline;
	}

	/** 참석 수락 (기한을 지운다). 확정 신청만, 여러 번 눌러도 같다. */
	public void accept() {
		if (status != ReservationStatus.CONFIRMED) {
			throw new IllegalStateException("only CONFIRMED can accept: " + status);
		}
		acceptBy = null;
	}

	public Attendance getAttendance() {
		return attendance;
	}

	/** 출석 표시 (null 이면 표시 지움). 확정 신청만. */
	public void markAttendance(Attendance value) {
		if (status != ReservationStatus.CONFIRMED) {
			throw new IllegalStateException("only CONFIRMED can be marked: " + status);
		}
		attendance = value;
	}

	/** 대기 → 확정. 대기 상태가 아니면 승격하지 않는다. */
	public void promote() {
		if (status != ReservationStatus.WAITING) {
			throw new IllegalStateException("only WAITING can be promoted: " + status);
		}
		status = ReservationStatus.CONFIRMED;
	}

	/** 이미 취소된 신청이면 아무것도 바꾸지 않는다 (반복 취소에도 좌석은 한 번만 반환). */
	public void cancel(Instant now) {
		if (status == ReservationStatus.CANCELLED) {
			return;
		}
		status = ReservationStatus.CANCELLED;
		cancelledAt = now;
		acceptBy = null;
	}

	public boolean isActive() {
		return status != ReservationStatus.CANCELLED;
	}

	public Long getId() {
		return id;
	}

	public StudySession getStudySession() {
		return studySession;
	}

	public Account getAccount() {
		return account;
	}

	public ReservationStatus getStatus() {
		return status;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getCancelledAt() {
		return cancelledAt;
	}

}
