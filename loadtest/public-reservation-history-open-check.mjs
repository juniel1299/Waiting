// 공개 배포의 예약 변경 이력(V22)을 비밀번호 없이 확인한다: 비회원과 데모 체험 계정만.
// 바꾸는 데이터: 데모 시작 1회(체험 회차·신청·이력은 30분 뒤 서버가 지움).
// 실행: node loadtest/public-reservation-history-open-check.mjs
import { BASE, Client } from "./lib/public-client.mjs";

const results = [];
const record = (name, ok, detail) => {
  results.push(ok);
  console.log(`${ok ? "성공" : "실패"} | ${name} | ${detail}`);
};

console.log(`시작 ${new Date().toISOString()} ${BASE}`);
const anon = new Client();
const anonCalls = await Promise.all([anon.req("GET", "/api/reservations/1/history"), anon.req("GET", "/api/sessions/1/reservations/1/history")]);
record("비회원 이력 조회 401", anonCalls.every((r) => r.status === 401), anonCalls.map((r) => r.status).join(", "));

const demo = new Client();
const start = await demo.req("POST", "/api/demo/start");
record("데모 시작", start.status === 201, `${start.status}`);
const sessionId = start.body?.sessionId;
const wait = await demo.req("POST", `/api/sessions/${sessionId}/waitlist`);
record("체험 회차 대기 신청", wait.status === 201 && wait.body?.status === "WAITING", `${wait.status} ${wait.body?.status}`);
const mine = wait.body?.id;
const cancel = await demo.req("POST", "/api/demo/sample-cancel");
record("샘플 참가자 취소", cancel.status === 200, `${cancel.status}`);

const history = await demo.req("GET", `/api/reservations/${mine}/history`);
const reasons = (history.body?.events ?? []).map((e) => e.reason);
record("새 백엔드(V22): 내 신청 이력 = 대기 신청 → 취소 자리 배정으로 확정",
  history.status === 200 && history.body?.recordedFromStart === true && reasons.join(",") === "WAITLISTED,PROMOTED_AFTER_CANCEL",
  `${history.status} ${reasons.join(" → ")}`);
const text = JSON.stringify(history.body ?? {});
record("이력 응답에 처리자·계정 식별자 없음", !/actorAccountId|accountId|loginId/.test(text), `${text.length}자`);

const otherSample = await demo.req("GET", `/api/reservations/${mine - 1}/history`);
record("다른 사람(샘플 참가자) 신청 이력 404", otherSample.status === 404, `${otherSample.status} ${otherSample.body?.code}`);
const manager = await demo.req("GET", `/api/sessions/${sessionId}/reservations/${mine}/history`);
record("데모 회차는 관리 경로로 드러나지 않음 404", manager.status === 404, `${manager.status} ${manager.body?.code}`);

const failed = results.filter((ok) => !ok).length;
console.log(`결과: 성공 ${results.length - failed} / 실패 ${failed}`);
process.exitCode = failed ? 1 : 0;
