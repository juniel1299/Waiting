package com.daumjari.reservation;

/**
 * 예약 변경 이력의 사유. 직접 행위(예약·대기·본인 취소)와 자동 승격의 원인(취소·정원 증설·탈퇴)을 구분한다.
 * 문자열은 V22 의 reservation_history_reason_check 와 같아야 한다.
 */
public enum HistoryReason {
	/** 빈자리에 바로 예약 확정 (신청 생성). */
	RESERVED,
	/** 대기 신청 (신청 생성). */
	WAITLISTED,
	/** 본인이 확정·대기를 취소. 데모 체험의 샘플 참가자 취소도 그 참가자의 취소로 기록된다. */
	CANCELLED_BY_SELF,
	/** 확정자 취소로 생긴 자리에 대기 순서대로 확정. */
	PROMOTED_AFTER_CANCEL,
	/** 정원 증설로 대기 순서대로 확정. */
	PROMOTED_BY_CAPACITY,
	/** 회원 탈퇴(본인·운영자 강제탈퇴) 정리로 취소. */
	CANCELLED_BY_WITHDRAWAL,
	/** 탈퇴로 생긴 자리에 대기 순서대로 확정. */
	PROMOTED_AFTER_WITHDRAWAL,
	/** 대기에서 확정된 뒤 수락 기한까지 '참석할게요'를 누르지 않아 취소. */
	CANCELLED_ACCEPT_EXPIRED
}
