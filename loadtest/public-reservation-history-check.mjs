// 공개 배포의 예약 변경 이력을 전용 가입 계정 4개로 확인하고 정리한다(운영자 비밀번호 필요 없음).
// 사람이 직접 실행한다: node loadtest/public-reservation-history-check.mjs
// 비밀번호는 실행 중에만 무작위로 만들고 출력·저장하지 않는다. 같은 IP 가입 제한(15분 5회) 안에서 4개만 가입한다.
//
// 흐름: 생성자 O 가 정원 1 회차를 만든다 → P1 예약, P2·P3 대기 → P1 취소(P2 취소 승격) → O 가 정원 2로 증설(P3 증설 승격)
//       → 본인·관리 경로 이력과 권한 거절 확인 → O 가 회차 삭제(신청·이력 함께 삭제) → 네 계정 탈퇴.
import { BASE, Client, expect, log } from "./lib/public-client.mjs";

const tag = new Date().toISOString().slice(5, 16).replace(/\D/g, "");
const names = ["o", "p1", "p2", "p3"].map((k) => [k, new Client(`qa_rh${k}${tag}`)]);
const c = Object.fromEntries(names);
let sessionId = null;
const results = [];
const check = (name, ok, detail) => {
  results.push(ok);
  log(`${ok ? "성공" : "실패"} | ${name} | ${detail}`);
};
const reasons = (r) => (r.body?.events ?? []).map((e) => e.reason).join(",");

try {
  for (const [k, client] of names) log(k, client.loginId, await client.signupAndLogin());
  const s = await c.o.req("POST", "/api/sessions", {
    title: `이력 점검 ${tag}`, startsAt: new Date(Date.now() + 3 * 864e5).toISOString(), location: "점검용", capacity: 1,
  });
  expect(s.status === 201, `회차 만들기 ${s.status}`);
  sessionId = s.body.id;
  const r1 = (await c.p1.req("POST", `/api/sessions/${sessionId}/reservations`)).body.id;
  const r2 = (await c.p2.req("POST", `/api/sessions/${sessionId}/waitlist`)).body.id;
  const r3 = (await c.p3.req("POST", `/api/sessions/${sessionId}/waitlist`)).body.id;
  const again = await c.p1.req("POST", `/api/sessions/${sessionId}/reservations`);
  check("중복 예약은 기존 신청 200", again.status === 200, `${again.status}`);
  await c.p1.req("POST", `/api/reservations/${r1}/cancel`);
  const twice = await c.p1.req("POST", `/api/reservations/${r1}/cancel`);
  check("반복 취소 200", twice.status === 200, `${twice.status}`);
  const cap = await c.o.req("PATCH", `/api/sessions/${sessionId}/capacity`, { capacity: 2 });
  check("정원 증설 → 1명 승격", cap.status === 200 && cap.body?.promotedCount === 1, `${cap.status} promoted=${cap.body?.promotedCount}`);

  const h1 = await c.p1.req("GET", `/api/reservations/${r1}/history`);
  check("P1: 예약 확정 → 본인 취소(반복 취소는 한 번만)", reasons(h1) === "RESERVED,CANCELLED_BY_SELF", reasons(h1));
  const h2 = await c.p2.req("GET", `/api/reservations/${r2}/history`);
  check("P2: 대기 신청 → 취소 자리 배정으로 확정", reasons(h2) === "WAITLISTED,PROMOTED_AFTER_CANCEL", reasons(h2));
  const h3 = await c.p3.req("GET", `/api/reservations/${r3}/history`);
  check("P3: 대기 신청 → 정원 증설로 확정", reasons(h3) === "WAITLISTED,PROMOTED_BY_CAPACITY", reasons(h3));
  const m2 = await c.o.req("GET", `/api/sessions/${sessionId}/reservations/${r2}/history`);
  check("생성자: 관리 경로로 P2 이력, 처리자·계정 식별자 없음",
    m2.status === 200 && reasons(m2) === "WAITLISTED,PROMOTED_AFTER_CANCEL" && !/actorAccountId|accountId|loginId/.test(JSON.stringify(m2.body)), `${m2.status}`);
  const deny1 = await c.p1.req("GET", `/api/reservations/${r2}/history`);
  check("P1 이 P2 신청 이력 → 404", deny1.status === 404, `${deny1.status} ${deny1.body?.code}`);
  const deny2 = await c.p2.req("GET", `/api/sessions/${sessionId}/reservations/${r2}/history`);
  check("참가자가 관리 경로 → 403", deny2.status === 403, `${deny2.status} ${deny2.body?.code}`);
} finally {
  if (sessionId) log("정리: 회차 삭제(신청·이력 함께)", (await c.o.req("DELETE", `/api/sessions/${sessionId}`)).status);
  for (const [k, client] of names) {
    if (client.loggedIn) log(`정리: ${k} 탈퇴`, (await client.req("POST", "/api/me/withdraw", { password: client.password })).status);
  }
  log("Neon SQL 편집기에서 확인(기대값 0 | 0: 남은 이력, 탈퇴하지 않은 점검 계정):");
  console.log(`select (select count(*) from reservation_history h join reservation r on r.id = h.reservation_id where r.study_session_id = ${sessionId ?? "NULL"}) as history_left,
       (select count(*) from account where login_id like 'qa_rh%${tag}') as qa_accounts_left;`);
}
const failed = results.filter((ok) => !ok).length;
log(`결과: 성공 ${results.length - failed} / 실패 ${failed}`);
process.exitCode = failed ? 1 : 0;
