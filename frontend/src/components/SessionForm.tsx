"use client";

import { useState, type FormEvent } from "react";

import { api, errorMessage, isoToSeoulLocal, seoulLocalToIso, type StudySession } from "@/lib/api";

interface SessionFormProps {
  submitLabel: string;
  /** 있으면 수정(제목·시작·장소, PATCH). 정원은 회차 관리 화면에서 바꾼다 (대기자 승격이 따르므로). */
  session?: StudySession;
  /** weeks: 반복으로 만든 회차 수 (수정·한 번이면 1). session 은 첫 회차. */
  onSaved: (session: StudySession, weeks: number) => unknown;
  /** 모임 회차로 만들 때 그 모임 (모임 운영자만) */
  clubId?: number;
}

/** 반복 선택지: 한 번 ~ 매주 12회 (서버 상한과 같다). */
const REPEAT_CHOICES = Array.from({ length: 12 }, (_, i) => i + 1);

/** 회차 만들기·수정. 생성자는 서버가 로그인 세션에서 정한다. */
export function SessionForm({ submitLabel, session, onSaved, clubId }: SessionFormProps) {
  const editing = session !== undefined;
  const [title, setTitle] = useState(session?.title ?? "");
  const [startsAt, setStartsAt] = useState(session ? isoToSeoulLocal(session.startsAt) : "");
  const [location, setLocation] = useState(session?.location ?? "");
  const [capacity, setCapacity] = useState("");
  const [repeatWeeks, setRepeatWeeks] = useState("1");
  const [notice, setNotice] = useState<{ kind: "status" | "alert"; text: string } | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    try {
      const body = { title, startsAt: seoulLocalToIso(startsAt), location };
      const { data } = editing
        ? await api<StudySession>(`/api/sessions/${session.id}`, { method: "PATCH", body })
        : await api<StudySession>("/api/sessions", {
            method: "POST",
            body: { ...body, capacity: Number(capacity), repeatWeeks: Number(repeatWeeks), clubId },
          });
      const weeks = editing ? 1 : Number(repeatWeeks);
      setNotice({ kind: "status", text: editing ? "회차를 수정했어요." : weeks > 1 ? `회차 ${weeks}개를 만들었어요.` : "회차를 등록했어요." });
      if (!editing) {
        setTitle("");
        setStartsAt("");
        setLocation("");
        setCapacity("");
        setRepeatWeeks("1");
      }
      await onSaved(data, weeks);
    } catch (e) {
      setNotice({ kind: "alert", text: errorMessage(e) });
    }
    setBusy(false);
  }

  return (
    <form onSubmit={submit} className="form">
      <label>
        제목
        <input value={title} onChange={(e) => setTitle(e.target.value)} maxLength={100} required />
      </label>
      <label>
        시작 일시 (서울)
        <input type="datetime-local" value={startsAt} onChange={(e) => setStartsAt(e.target.value)} required />
      </label>
      <label>
        장소
        <input value={location} onChange={(e) => setLocation(e.target.value)} maxLength={200} required />
      </label>
      {!editing && (
        <label>
          정원
          <input
            type="number"
            min={1}
            max={1000}
            value={capacity}
            onChange={(e) => setCapacity(e.target.value)}
            required
          />
        </label>
      )}
      {!editing && (
        <label>
          반복
          <select value={repeatWeeks} onChange={(e) => setRepeatWeeks(e.target.value)}>
            {REPEAT_CHOICES.map((n) => (
              <option key={n} value={n}>
                {n === 1 ? "한 번만" : `매주, ${n}회`}
              </option>
            ))}
          </select>
        </label>
      )}
      <button type="submit" disabled={busy}>
        {submitLabel}
      </button>
      {notice && <p role={notice.kind}>{notice.text}</p>}
    </form>
  );
}
