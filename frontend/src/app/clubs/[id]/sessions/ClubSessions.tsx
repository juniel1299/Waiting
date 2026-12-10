"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";

import { AuthGate } from "@/components/AuthGate";
import { SessionForm } from "@/components/SessionForm";
import { api, errorMessage, formatSeoul, STATUS_LABEL, type StudySession } from "@/lib/api";
import type { Club } from "@/lib/club";

export function ClubSessions() {
  const { id } = useParams<{ id: string }>();
  return <AuthGate>{() => <SessionList clubId={id} />}</AuthGate>;
}

/** 모임 회차: 누구나 목록을 보고, 모임 회원만 예약한다. 모임 운영자(만든 사람 포함)는 여기서 모임 회차를 연다. */
function SessionList({ clubId }: { clubId: string }) {
  const [club, setClub] = useState<Club | null>(null);
  const [sessions, setSessions] = useState<StudySession[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(
    () =>
      Promise.all([api<Club>(`/api/clubs/${clubId}`), api<StudySession[]>(`/api/clubs/${clubId}/sessions`)])
        .then(([c, s]) => {
          setClub(c.data);
          setSessions(s.data);
          setError(null);
        })
        .catch((e: unknown) => setError(errorMessage(e))),
    [clubId],
  );
  useEffect(() => {
    load();
  }, [load]);

  if (error) {
    return (
      <p role="alert">
        {error}{" "}
        <button type="button" className="secondary" onClick={() => void load()}>
          다시 시도
        </button>
      </p>
    );
  }
  if (!club || !sessions) return <p>불러오는 중…</p>;

  return (
    <>
      <Link href={`/clubs/${clubId}`} className="link">
        ← {club.name}
      </Link>
      <h1>모임 회차</h1>
      <p className="meta">모임 회원만 예약·대기 신청할 수 있어요.</p>
      {sessions.length === 0 ? (
        <p>아직 열린 모임 회차가 없어요.</p>
      ) : (
        <ul className="cards">
          {sessions.map((s) => (
            <li key={s.id} className="card">
              <Link href={`/sessions/${s.id}`} className="title">
                {s.title}
              </Link>
              <span className="meta">
                {formatSeoul(s.startsAt)} · {s.location}
              </span>
              <span className="meta">
                {STATUS_LABEL[s.status]} · 잔여석 {s.remainingSeats} / {s.capacity}
              </span>
            </li>
          ))}
        </ul>
      )}
      {club.myRole === "MANAGER" && (
        <section aria-labelledby="club-session-new">
          <h2 id="club-session-new">모임 회차 만들기</h2>
          <SessionForm submitLabel="모임 회차 만들기" clubId={club.id} onSaved={() => load()} />
        </section>
      )}
    </>
  );
}
