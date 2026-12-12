package com.daumjari.reservation;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.daumjari.auth.SessionUser;
import com.daumjari.reservation.ReservationDtos.ReservationResponse;
import com.daumjari.reservation.ReservationDtos.ReserveResult;
import com.daumjari.reservation.ReservationHistoryQuery.HistoryView;

/** 참가자 전용 (SecurityConfig). 대상 계정은 항상 세션 사용자다. */
@RestController
public class ReservationController {

	private final ReservationService service;

	private final ReservationHistoryQuery history;

	private final ReservationCalendar calendar;

	public ReservationController(ReservationService service, ReservationHistoryQuery history, ReservationCalendar calendar) {
		this.service = service;
		this.history = history;
		this.calendar = calendar;
	}

	/** 새로 확정하면 201, 이미 활성 신청이 있으면 그 신청을 200 으로 돌려준다. */
	@PostMapping("/api/sessions/{sessionId}/reservations")
	public ResponseEntity<ReservationResponse> reserve(@PathVariable Long sessionId,
			@AuthenticationPrincipal SessionUser user) {
		return toEntity(service.reserve(sessionId, user.id()));
	}

	/** 마감 회차 대기 신청. 새로 대기하면 201, 이미 활성 신청(확정·대기)이 있으면 그 신청을 200. */
	@PostMapping("/api/sessions/{sessionId}/waitlist")
	public ResponseEntity<ReservationResponse> waitlist(@PathVariable Long sessionId,
			@AuthenticationPrincipal SessionUser user) {
		return toEntity(service.waitlist(sessionId, user.id()));
	}

	private static ResponseEntity<ReservationResponse> toEntity(ReserveResult result) {
		return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK)
			.body(result.reservation());
	}

	@PostMapping("/api/reservations/{reservationId}/accept")
	public ReservationResponse accept(@PathVariable Long reservationId, @AuthenticationPrincipal SessionUser user) {
		return service.accept(reservationId, user.id());
	}

	@PostMapping("/api/reservations/{reservationId}/cancel")
	public ReservationResponse cancel(@PathVariable Long reservationId, @AuthenticationPrincipal SessionUser user) {
		return service.cancel(reservationId, user.id());
	}

	/** 내 신청의 변경 이력. 남의 신청은 존재를 드러내지 않고 404. */
	@GetMapping("/api/reservations/{reservationId}/history")
	public HistoryView history(@PathVariable Long reservationId, @AuthenticationPrincipal SessionUser user) {
		return history.ofOwn(reservationId, user.id())
			.orElseThrow(() -> new com.daumjari.common.ApiException(com.daumjari.common.ErrorCode.RESERVATION_NOT_FOUND));
	}

	/** 본인의 확정 신청을 캘린더 파일로. 남의 신청·취소·대기 신청은 404. */
	@GetMapping("/api/reservations/{reservationId}/calendar.ics")
	public ResponseEntity<String> calendar(@PathVariable Long reservationId, @AuthenticationPrincipal SessionUser user) {
		String ics = calendar.ofOwnConfirmed(reservationId, user.id())
			.orElseThrow(() -> new com.daumjari.common.ApiException(com.daumjari.common.ErrorCode.RESERVATION_NOT_FOUND));
		return ResponseEntity.ok()
			.contentType(new MediaType("text", "calendar", StandardCharsets.UTF_8))
			.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"daumjari-" + reservationId + ".ics\"")
			.body(ics);
	}

	@GetMapping("/api/me/reservations")
	public List<ReservationResponse> mine(@AuthenticationPrincipal SessionUser user) {
		return service.mine(user.id());
	}

}
