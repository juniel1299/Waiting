"use client";

import { useCallback, useEffect, useId, useState, type FormEvent } from "react";

import { api, errorMessage, formatSeoul } from "@/lib/api";

interface Review {
  id: number;
  rating: number;
  body: string;
  authorLabel: string;
  createdAt: string;
  mine: boolean;
}

interface Reviews {
  items: Review[];
  count: number;
  average: number | null;
  canWrite: boolean;
}

const RATINGS = [5, 4, 3, 2, 1];
const stars = (n: number) => "★".repeat(n) + "☆".repeat(5 - n);

/** 회차 후기: 누구나 보고, 서버가 canWrite 로 허락한 사람(출석한 참가자, 한 번)에게만 쓰기 폼을 보인다. */
export function SessionReviews({ sessionId }: { sessionId: string | number }) {
  const id = useId();
  const [data, setData] = useState<Reviews | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [rating, setRating] = useState("5");
  const [body, setBody] = useState("");
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState<{ kind: "status" | "alert"; text: string } | null>(null);

  const load = useCallback(
    () =>
      api<Reviews>(`/api/sessions/${sessionId}/reviews`)
        .then((res) => {
          setData(res.data);
          setError(null);
        })
        .catch((e: unknown) => setError(errorMessage(e))),
    [sessionId],
  );
  useEffect(() => {
    load();
  }, [load]);

  async function submit(e: FormEvent) {
    e.preventDefault();
    setBusy(true);
    try {
      await api(`/api/sessions/${sessionId}/reviews`, { method: "POST", body: { rating: Number(rating), body } });
      setBody("");
      setNotice({ kind: "status", text: "후기를 남겼어요." });
      await load();
    } catch (err) {
      setNotice({ kind: "alert", text: errorMessage(err) });
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="panel" aria-labelledby={`${id}-title`}>
      <h2 id={`${id}-title`}>후기</h2>
      {error && <p role="alert">{error}</p>}
      {!data && !error && <p>불러오는 중…</p>}
      {data && (
        <>
          <p className="meta">{data.average === null ? "아직 후기가 없어요." : `평균 ${data.average.toFixed(1)}점 · ${data.count}개`}</p>
          {data.items.length > 0 && (
            <ul className="cards">
              {data.items.map((r) => (
                <li key={r.id} className="card">
                  <span aria-label={`별점 ${r.rating}점`}>{stars(r.rating)}</span>
                  <p className="wrap-anywhere">{r.body}</p>
                  <span className="meta">
                    {r.mine ? "내 후기" : r.authorLabel} · {formatSeoul(r.createdAt)}
                  </span>
                </li>
              ))}
            </ul>
          )}
          {data.canWrite && (
            <form onSubmit={submit}>
              <label>
                별점
                <select value={rating} onChange={(e) => setRating(e.target.value)}>
                  {RATINGS.map((n) => (
                    <option key={n} value={n}>
                      {stars(n)} {n}점
                    </option>
                  ))}
                </select>
              </label>
              <label>
                후기 내용
                <textarea value={body} maxLength={500} rows={3} required onChange={(e) => setBody(e.target.value)} />
              </label>
              <button type="submit" disabled={busy || body.trim() === ""}>
                {busy ? "남기는 중…" : "후기 남기기"}
              </button>
            </form>
          )}
        </>
      )}
      {notice && <p role={notice.kind}>{notice.text}</p>}
    </section>
  );
}
