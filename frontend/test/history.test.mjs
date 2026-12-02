// 예약 변경 이력 문구 단위 검증. 실행: npm test
import assert from "node:assert/strict";
import { test } from "node:test";

import { eventLabel, formatHistoryTime, legacyNote } from "../src/lib/history.ts";

const ev = (reason, from = null, to = "CONFIRMED") => ({ at: "2026-11-29T05:00:00Z", reason, from, to });

test("직접 예약·대기 신청과 자동 승격 사유를 구분해 말한다", () => {
  assert.equal(eventLabel(ev("RESERVED")), "예약 확정");
  assert.equal(eventLabel(ev("WAITLISTED", null, "WAITING")), "대기 신청");
  assert.equal(eventLabel(ev("PROMOTED_AFTER_CANCEL", "WAITING")), "취소 자리 배정으로 예약 확정");
  assert.equal(eventLabel(ev("PROMOTED_BY_CAPACITY", "WAITING")), "정원 증설로 예약 확정");
  assert.equal(eventLabel(ev("PROMOTED_AFTER_WITHDRAWAL", "WAITING")), "탈퇴로 생긴 자리 배정으로 예약 확정");
  assert.equal(eventLabel(ev("CANCELLED_BY_WITHDRAWAL", "CONFIRMED", "CANCELLED")), "회원 탈퇴로 취소");
});

test("본인 취소는 확정·대기를 나누고, 관리 화면에서는 '참가자가'로 말한다", () => {
  assert.equal(eventLabel(ev("CANCELLED_BY_SELF", "CONFIRMED", "CANCELLED")), "본인이 예약 취소");
  assert.equal(eventLabel(ev("CANCELLED_BY_SELF", "WAITING", "CANCELLED")), "본인이 대기 취소");
  assert.equal(eventLabel(ev("CANCELLED_BY_SELF", "CONFIRMED", "CANCELLED"), "manager"), "참가자가 예약 취소");
  assert.equal(eventLabel(ev("CANCELLED_BY_SELF", "WAITING", "CANCELLED"), "manager"), "참가자가 대기 취소");
});

test("모르는 사유는 상태 변화로라도 보여 준다", () => {
  assert.equal(eventLabel(ev("SOMETHING_NEW", "WAITING", "CONFIRMED")), "대기 → 예약 확정");
});

test("시각은 서울 기준 월·일 24시간제", () => {
  assert.equal(formatHistoryTime("2026-11-29T05:00:00Z"), "11. 29. 14:00");
  assert.equal(formatHistoryTime("2026-11-28T15:30:00Z"), "11. 29. 00:30");
});

test("이력 도입 전 신청은 기록으로 확인되는 시각만 안내한다", () => {
  assert.equal(legacyNote({ recordedFromStart: true, legacy: null }), null);
  const note = legacyNote({ recordedFromStart: false, legacy: { createdAt: "2026-11-20T01:00:00Z", cancelledAt: null } });
  assert.match(note, /변경 이력을 기록하기 전에 만든 신청이에요/);
  assert.match(note, /신청 2026\. 11\. 20\./);
  assert.doesNotMatch(note, /취소/);
  const cancelled = legacyNote({
    recordedFromStart: false,
    legacy: { createdAt: "2026-11-20T01:00:00Z", cancelledAt: "2026-11-21T03:00:00Z" },
  });
  assert.match(cancelled, /취소 2026\. 11\. 21\./);
});
