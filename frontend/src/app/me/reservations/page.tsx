"use client";

import Link from "next/link";
import { useCallback, useEffect, useRef, useState } from "react";

import { AuthGate } from "@/components/AuthGate";
import { HistoryToggle } from "@/components/ReservationHistory";
import { api, ATTENDANCE_LABEL, errorMessage, formatSeoul, type Reservation } from "@/lib/api";
import { useVisiblePolling } from "@/lib/useVisiblePolling";
import { describeChange, HIGHLIGHT_MS } from "@/lib/reservationChange";

export default function MyReservationsPage() {
  return (
    <AuthGate>
      {(me) => (me.role === "PARTICIPANT" ? <MyReservations /> : <p>운영자 계정에는 신청 내역이 없어요.</p>)}
    </AuthGate>
  );
}

const CANCELLED_PAGE = 20;

function statusLabel(r: Reservation): string {
  return r.status === "WAITING" ? `대기 ${r.waitingPosition}번` : "예약 확정";
}

/**
 * 내 활성 신청(확정·대기)을 시작 시각 순으로 모아 보여준다. 서버가 세션 계정의 신청만 돌려준다.
 * 상세 화면과 같은 폴링(보이는 동안 5초, 탭 복귀·재연결 즉시)으로 승격 같은 변화를 따라간다.
 */
function MyReservations() {
  const [items, setItems] = useState<Reservation[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [connectionLost, setConnectionLost] = useState(false);
  // 숨겨 뒀던 화면이 다시 보일 때 서버 응답 전까지 옛 상태를 현재처럼 보이지 않게 한다 (상세와 같은 방식)
  const [verifying, setVerifying] = useState(false);
  const requestSeq = useRef(0);
  // 다른 사람의 취소로 순번이 앞당겨지거나 확정된 신청: 잠깐 강조하고 안내한다
  const previous = useRef<Map<number, Reservation>>(new Map());
  const [changes, setChanges] = useState<{ ids: number[]; text: string } | null>(null);
  const highlightTimer = useRef<ReturnType<typeof setTimeout>>(undefined);
  useEffect(() => () => clearTimeout(highlightTimer.current), []);

  const applyIfLatest = useCallback((seq: number, data: Reservation[]) => {
    if (seq === requestSeq.current) {
      const found = data
        .map((r) => ({ r, text: describeChange(previous.current.get(r.id) ?? null, r) }))
        .filter((c): c is { r: Reservation; text: string } => c.text !== null);
      if (found.length > 0) {
        setChanges({ ids: found.map((c) => c.r.id), text: found.map((c) => `${c.r.sessionTitle}: ${c.text}`).join(" ") });
        clearTimeout(highlightTimer.current);
        highlightTimer.current = setTimeout(() => setChanges((c) => c && { ...c, ids: [] }), HIGHLIGHT_MS);
      }
      previous.current = new Map(data.map((r) => [r.id, r]));
      setItems(data);
      setError(null);
      setConnectionLost(false);
      setVerifying(false);
    }
  }, []);

  /** 겹친 조회는 마지막에 시작한 것만 반영한다 (지난 조회의 응답·실패는 무시). */
  const load = useCallback(async () => {
    const seq = ++requestSeq.current;
    try {
      applyIfLatest(seq, (await api<Reservation[]>("/api/me/reservations")).data);
    } catch (e) {
      if (seq === requestSeq.current) throw e;
    }
  }, [applyIfLatest]);

  useEffect(() => {
    const seq = ++requestSeq.current;
    api<Reservation[]>("/api/me/reservations")
      .then(({ data }) => applyIfLatest(seq, data))
      .catch((e: unknown) => {
        if (seq === requestSeq.current) setError(errorMessage(e));
      });
    return () => setVerifying(true);
  }, [applyIfLatest]);

  const retry = () => {
    setError(null);
    load().catch((e: unknown) => setError(errorMessage(e)));
  };

  useVisiblePolling({
    refresh: () => void load().catch(() => setConnectionLost(true)),
    onConnectionChange: (online) => setConnectionLost(!online),
  });

  const active = items
    ?.filter((r) => r.status !== "CANCELLED")
    .sort((a, b) => a.startsAt.localeCompare(b.startsAt) || a.id - b.id);
  // 취소한 신청도 변경 이력을 찾아볼 수 있게: 최근 취소 순
  const cancelled = items
    ?.filter((r) => r.status === "CANCELLED")
    .sort((a, b) => (b.cancelledAt ?? b.createdAt).localeCompare(a.cancelledAt ?? a.createdAt) || b.id - a.id);
  // 노쇼 확인: 회차 생성자가 결석으로 표시한 내 신청 수 (생성자의 명단에도 같은 수가 보인다)
  const absences = items?.filter((r) => r.attendance === "ABSENT").length ?? 0;
  const [acceptNotice, setAcceptNotice] = useState<{ kind: "status" | "alert"; text: string } | null>(null);

  async function accept(r: Reservation) {
    try {
      await api(`/api/reservations/${r.id}/accept`, { method: "POST" });
      setAcceptNotice({ kind: "status", text: "참석을 수락했어요." });
    } catch (e) {
      setAcceptNotice({ kind: "alert", text: errorMessage(e) });
    }
    await load().catch(() => setConnectionLost(true));
  }
  const [showCancelled, setShowCancelled] = useState(false);
  // 취소 신청이 많아도 화면이 끝없이 길어지지 않게 최근 것부터 나눠 보여 준다
  const [cancelledShown, setCancelledShown] = useState(CANCELLED_PAGE);

  return (
    <>
      <h1>내 신청</h1>
      {absences > 0 && (
        <p className="meta">지금까지 결석 {absences}회 · 회차를 만든 사람의 명단에도 결석 횟수가 보여요.</p>
      )}
      {verifying && !error && <p role="status">최신 상태 확인 중…</p>}
      {changes && <p role="status">{changes.text}</p>}
      {acceptNotice && <p role={acceptNotice.kind}>{acceptNotice.text}</p>}
      {error && (
        <p role="alert">
          {error}{" "}
          <button type="button" className="secondary" onClick={retry}>
            다시 시도
          </button>
        </p>
      )}
      {active === undefined && !error && <p>불러오는 중…</p>}
      {active?.length === 0 && (
        <p>
          아직 신청한 회차가 없어요.{" "}
          <Link href="/sessions" className="link">
            회차 목록 보기
          </Link>
        </p>
      )}
      {active && active.length > 0 && (
        <ul className="cards">
          {active.map((r) => (
            <li key={r.id} className="card">
              <Link href={`/sessions/${r.sessionId}`} className="title">
                {r.sessionTitle}
              </Link>
              <span className="meta">
                {formatSeoul(r.startsAt)} · {r.location}
              </span>
              <span>
                <span
                  data-testid="reservation-status"
                  data-changed={changes?.ids.includes(r.id) || undefined}
                  className={r.status === "WAITING" ? "badge" : "badge confirmed"}>
                  {verifying || error ? "확인 중…" : statusLabel(r)}
                </span>
                {r.attendance && (
                  <>
                    {" "}
                    <span data-testid="attendance" className="badge">
                      {ATTENDANCE_LABEL[r.attendance]}
                    </span>
                  </>
                )}
              </span>
              {r.acceptBy && r.status === "CONFIRMED" && (
                <p className="meta">
                  {formatSeoul(r.acceptBy)}까지 참석을 수락해 주세요. 지나면 다음 대기자에게 자리가 넘어가요.
                </p>
              )}
              <div className="card-actions">
                {r.acceptBy && r.status === "CONFIRMED" && !verifying && !error && (
                  <button type="button" aria-label={`${r.sessionTitle} 참석할게요`} onClick={() => void accept(r)}>
                    참석할게요
                  </button>
                )}
                <HistoryToggle path={`/api/reservations/${r.id}/history`} label={r.sessionTitle} />
                {r.status === "CONFIRMED" && !verifying && !error && (
                  // 서버가 text/calendar 로 내려주어 iPhone 에서는 바로 '캘린더에 추가' 화면이 열린다
                  <a
                    href={`/api/reservations/${r.id}/calendar.ics`}
                    className="button-link secondary-link"
                    aria-label={`${r.sessionTitle} 캘린더에 추가`}>
                    캘린더에 추가
                  </a>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}
      {cancelled && cancelled.length > 0 && (
        <section aria-labelledby="cancelled-title" className="cancelled-reservations">
          <h2 id="cancelled-title">취소한 신청</h2>
          <button
            type="button"
            className="secondary"
            aria-expanded={showCancelled}
            aria-controls={showCancelled ? "cancelled-list" : undefined}
            onClick={() => setShowCancelled((v) => !v)}
          >
            취소한 신청 {cancelled.length}개 {showCancelled ? "접기" : "보기"}
          </button>
          {showCancelled && (
            <ul id="cancelled-list" className="cards">
              {cancelled.slice(0, cancelledShown).map((r) => (
                <li key={r.id} className="card">
                  <Link href={`/sessions/${r.sessionId}`} className="title">
                    {r.sessionTitle}
                  </Link>
                  <span className="meta">
                    {formatSeoul(r.startsAt)} · {r.location}
                  </span>
                  <span>
                    <span className="badge">취소됨{r.cancelledAt ? ` · ${formatSeoul(r.cancelledAt)}` : ""}</span>
                  </span>
                  <div className="card-actions">
                    <HistoryToggle path={`/api/reservations/${r.id}/history`} label={r.sessionTitle} />
                  </div>
                </li>
              ))}
            </ul>
          )}
          {showCancelled && cancelled.length > cancelledShown && (
            <button type="button" className="secondary" onClick={() => setCancelledShown((n) => n + CANCELLED_PAGE)}>
              취소한 신청 더 보기 ({cancelled.length - cancelledShown}개 남음)
            </button>
          )}
        </section>
      )}
      {connectionLost && <p className="meta">연결이 끊겼어요. 다시 연결되면 바로 최신 상태로 바꿀게요.</p>}
    </>
  );
}
