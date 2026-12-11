package com.daumjari.studysession;

import java.time.Instant;

import com.daumjari.demo.DemoTrials.DemoInfo;
import com.daumjari.reservation.ReservationStatus;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class SessionDtos {

	private SessionDtos() {
	}

	public enum SessionStatus {
		OPEN,
		FULL,
		STARTED
	}

	/** 참가자·운영자 공통 회차 응답. 다른 참가자 정보는 담지 않는다. */
	public record SessionResponse(Long id, String title, Instant startsAt, String location, int capacity,
			long confirmedCount, long remainingSeats, long waitingCount, SessionStatus status,
			MyReservation myReservation, DemoInfo demo, boolean canManage, boolean canDelete, ClubInfo club) {
	}

	/** 모임 회차의 모임 (member: 조회자가 지금 그 모임 회원인지 — 예약 가능 여부 안내용). */
	public record ClubInfo(Long id, String name, boolean member) {
	}

	/** 회차 수정 (제목·시작·장소). 정원은 ChangeCapacityRequest. 생성자는 받지 않는다. */
	public record EditSessionRequest(@NotBlank @Size(max = 100) String title, @NotNull Instant startsAt,
			@NotBlank @Size(max = 200) String location) {
	}

	/** 조회한 사용자 본인의 활성 신청(확정·대기). 없으면 null. waitingPosition 은 대기일 때만 (1부터). */
	public record MyReservation(Long id, ReservationStatus status, Integer waitingPosition) {
	}

	/** repeatWeeks: 매주 같은 시각으로 몇 회 만들지 (1~12, 없으면 한 번). */
	public record CreateSessionRequest(@NotBlank @Size(max = 100) String title, @NotNull Instant startsAt,
			@NotBlank @Size(max = 200) String location, @NotNull @Min(1) @Max(1000) Integer capacity,
			@Min(1) @Max(12) Integer repeatWeeks, Long clubId) {

		int weeks() {
			return repeatWeeks == null ? 1 : repeatWeeks;
		}
	}

	public record ChangeCapacityRequest(@NotNull @Min(1) @Max(1000) Integer capacity) {
	}

	/** promotedCount: 늘어난 자리로 대기에서 확정된 인원. */
	public record CapacityChangeResponse(SessionResponse session, int promotedCount) {
	}

	/** 검색 결과 한 쪽. page 는 1부터, 범위를 넘은 쪽은 items 가 비고 totalElements 는 그대로. */
	public record SessionPage(java.util.List<SessionResponse> items, int page, int size, long totalElements,
			int totalPages) {
	}

	public record RosterEntry(Long reservationId, Long accountId, String loginId, String displayName,
			Instant reservedAt, com.daumjari.reservation.Attendance attendance, long absenceCount) {
	}

	/** 출석 표시. null 이면 표시를 지운다. */
	public record AttendanceRequest(com.daumjari.reservation.Attendance attendance) {
	}

}
