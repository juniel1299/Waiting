"use client";

import { useEffect, useId, useState } from "react";

import { api, errorMessage } from "@/lib/api";
import { eventLabel, formatHistoryTime, legacyNote, type ReservationHistory } from "@/lib/history";

/**
 * 신청 하나의 변경 이력(시간순, 서울 시각). 열릴 때마다 새로 불러오고, 불러오는 중·빈 이력·실패와 다시 시도를 보여 준다.
 * path 는 본인 경로(/api/reservations/{id}/history) 또는 회차 관리 경로. 권한은 서버가 다시 확인한다.
 */
export function HistoryPanel({ id, path, label, view }: { id: string; path: string; label: string; view: "self" | "manager" }) {
  const [data, setData] = useState<ReservationHistory | null>(null);
  const [failure, setFailure] = useState<string | null>(null);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let active = true;
    api<ReservationHistory>(path)
      .then((res) => {
        if (!active) return;
        setData(res.data);
        setFailure(null);
      })
      .catch((e: unknown) => active && setFailure(errorMessage(e)));
    return () => {
      active = false;
    };
  }, [path, attempt]);

  const note = data ? legacyNote(data) : null;
  return (
    <section id={id} className="history-panel" aria-label={`${label} 변경 이력`}>
      {failure && (
        <p role="alert">
          변경 이력을 불러오지 못했어요. {failure}{" "}
          <button type="button" className="secondary" onClick={() => setAttempt((n) => n + 1)}>
            다시 시도
          </button>
        </p>
      )}
      {!data && !failure && <p className="meta">변경 이력을 불러오는 중…</p>}
      {note && <p className="meta">{note}</p>}
      {data && data.events.length === 0 && !note && <p className="meta">아직 기록된 변경이 없어요.</p>}
      {data && data.events.length > 0 && (
        <ol className="history-list">
          {data.events.map((e, i) => (
            <li key={`${e.at}-${i}`}>
              <time dateTime={e.at}>{formatHistoryTime(e.at)}</time>
              <span>{eventLabel(e, view)}</span>
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}

/** '변경 이력' 버튼과 그 아래 펼쳐지는 이력. 버튼은 펼침 상태를 aria-expanded 로 알린다. */
export function HistoryToggle({ path, label, view = "self" }: { path: string; label: string; view?: "self" | "manager" }) {
  const [open, setOpen] = useState(false);
  const panelId = useId();
  return (
    <div className="history-toggle">
      <button
        type="button"
        className="secondary"
        aria-expanded={open}
        aria-controls={open ? panelId : undefined}
        aria-label={`${label} 변경 이력`}
        onClick={() => setOpen((v) => !v)}
      >
        변경 이력 {open ? "닫기" : "보기"}
      </button>
      {open && <HistoryPanel id={panelId} path={path} label={label} view={view} />}
    </div>
  );
}
