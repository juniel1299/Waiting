package com.daumjari.review;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.daumjari.auth.SessionUser;
import com.daumjari.review.SessionReviewService.Review;
import com.daumjari.review.SessionReviewService.Reviews;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@RestController
public class SessionReviewController {

	record WriteRequest(@NotNull @Min(1) @Max(5) Integer rating, @NotBlank @Size(max = 500) String body) {
	}

	private final SessionReviewService reviews;

	public SessionReviewController(SessionReviewService reviews) {
		this.reviews = reviews;
	}

	@GetMapping("/api/sessions/{id}/reviews")
	public Reviews list(@PathVariable Long id, @AuthenticationPrincipal SessionUser user) {
		return reviews.list(id, user);
	}

	@PostMapping("/api/sessions/{id}/reviews")
	@ResponseStatus(HttpStatus.CREATED)
	public Review write(@PathVariable Long id, @Valid @RequestBody WriteRequest request, @AuthenticationPrincipal SessionUser user) {
		return reviews.write(id, request.rating(), request.body(), user);
	}

}
