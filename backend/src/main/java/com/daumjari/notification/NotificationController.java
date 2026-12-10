package com.daumjari.notification;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.daumjari.auth.SessionUser;
import com.daumjari.notification.NotificationService.NotificationPage;
import com.daumjari.notification.NotificationService.Opened;
import com.daumjari.notification.NotificationService.UnreadCount;

/** 내 알림함. 로그인한 사람만 (/api/me/** 는 인증 필요). */
@RestController
public class NotificationController {

	private final NotificationService notifications;

	public NotificationController(NotificationService notifications) {
		this.notifications = notifications;
	}

	@GetMapping("/api/me/notifications")
	public NotificationPage list(@AuthenticationPrincipal SessionUser me) {
		return notifications.list(me);
	}

	@GetMapping("/api/me/notifications/unread-count")
	public UnreadCount unread(@AuthenticationPrincipal SessionUser me) {
		return notifications.unread(me);
	}

	@PostMapping("/api/me/notifications/{id}/read")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void read(@PathVariable Long id, @AuthenticationPrincipal SessionUser me) {
		notifications.read(id, me);
	}

	@PostMapping("/api/me/notifications/read-all")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void readAll(@AuthenticationPrincipal SessionUser me) {
		notifications.readAll(me);
	}

	/** 내 알림 하나 지우기. 남의 알림·없는 알림은 404. */
	@DeleteMapping("/api/me/notifications/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void delete(@PathVariable Long id, @AuthenticationPrincipal SessionUser me) {
		notifications.delete(id, me);
	}

	/** 읽은 알림 모두 지우기 (안 읽은 알림은 남긴다). */
	@DeleteMapping("/api/me/notifications/read")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void deleteRead(@AuthenticationPrincipal SessionUser me) {
		notifications.deleteRead(me);
	}

	@PostMapping("/api/me/notifications/{id}/open")
	public Opened open(@PathVariable Long id, @AuthenticationPrincipal SessionUser me) {
		return notifications.open(id, me);
	}

}
