// 예약 변경 이력: 응답 형태와 화면 문구. 처리자 계정은 서버가 내보내지 않는다.

export type HistoryStatus = "CONFIRMED" | "WAITING" | "CANCELLED";

export interface HistoryEvent {
  at: string;
  /** null 이면 신청 생성(직접 예약 확정·대기 신청) */
  from: HistoryStatus | null;
  to: HistoryStatus;
  reason: string;
}

export interface ReservationHistory {
  reservationId: number;
  sessionId: number;
  sessionTitle: string;
  status: HistoryStatus;
  /** false 면 이력 기록 전에 만든 신청: legacy 의 시각만 확인된다 */
  recordedFromStart: boolean;
  legacy: { createdAt: string; cancelledAt: string | null } | null;
  events: HistoryEvent[];
}

const STATUS_WORD: Record<HistoryStatus, string> = { CONFIRMED: "예약 확정", WAITING: "대기", CANCELLED: "취소" };

/** 본인 화면은 "본인이", 회차 관리 화면은 "참가자가". 직접 행위와 자동 승격 원인을 구분한다. */
export function eventLabel(event: HistoryEvent, view: "self" | "manager" = "self"): string {
  const who = view === "manager" ? "참가자가" : "본인이";
  switch (event.reason) {
    case "RESERVED":
      return "예약 확정";
    case "WAITLISTED":
      return "대기 신청";
    case "CANCELLED_BY_SELF":
      return `${who} ${event.from === "WAITING" ? "대기" : "예약"} 취소`;
    case "PROMOTED_AFTER_CANCEL":
      return "취소 자리 배정으로 예약 확정";
    case "PROMOTED_BY_CAPACITY":
      return "정원 증설로 예약 확정";
    case "CANCELLED_BY_WITHDRAWAL":
      return "회원 탈퇴로 취소";
    case "PROMOTED_AFTER_WITHDRAWAL":
      return "탈퇴로 생긴 자리 배정으로 예약 확정";
    case "CANCELLED_ACCEPT_EXPIRED":
      return "수락 기한이 지나 취소";
    default:
      return `${event.from ? STATUS_WORD[event.from] : "신청"} → ${STATUS_WORD[event.to]}`;
  }
}

const timeFormat = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  month: "numeric",
  day: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

const dateFormat = new Intl.DateTimeFormat("ko-KR", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "numeric",
  day: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  hourCycle: "h23",
});

/** 이력 줄의 시각: 서울 기준 "11. 29. 14:00". */
export function formatHistoryTime(iso: string): string {
  return timeFormat.format(new Date(iso));
}

/** 이력 도입 전 신청이면 기록으로 확인되는 시각만 담은 안내, 아니면 null. */
export function legacyNote(history: Pick<ReservationHistory, "recordedFromStart" | "legacy">): string | null {
  if (history.recordedFromStart || !history.legacy) return null;
  const parts = [`신청 ${dateFormat.format(new Date(history.legacy.createdAt))}`];
  if (history.legacy.cancelledAt) parts.push(`취소 ${dateFormat.format(new Date(history.legacy.cancelledAt))}`);
  return `변경 이력을 기록하기 전에 만든 신청이에요(${parts.join(", ")}). 처음 상태와 그 사이의 변경은 기록이 없고, 기록 시작 뒤 변경부터 보여요.`;
}
