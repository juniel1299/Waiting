"use client";

import Link from "next/link";
import { useParams } from "next/navigation";
import { useCallback, useEffect, useState } from "react";

import { AuthGate } from "@/components/AuthGate";
import { api, errorMessage, formatSeoul } from "@/lib/api";
import { memberRoleLabel, type Club, type ClubBan, type ClubMember } from "@/lib/club";

/** manage: 모임 안 "권한 관리" 탭(역할별 할 수 있는 일 + 만든 사람의 임명·회수·생성자 넘기기). 아니면 회원 목록만. */
export function Members({ manage = false }: { manage?: boolean }) {
  const { id } = useParams<{ id: string }>();
  return <AuthGate>{() => <MemberList clubId={id} manage={manage} />}</AuthGate>;
}

const CAPABILITIES: [string, string, string, string][] = [
  ["모임 게시판 읽기·쓰기, 댓글·추천", "○", "○", "○"],
  ["모임 공지 쓰기·수정·삭제", "✗", "○", "○"],
  ["다른 회원의 글·댓글 삭제", "✗", "○", "○"],
  ["모임 운영자 임명·회수", "✗", "✗", "○"],
  ["생성자 넘기기·모임 수정·삭제", "✗", "✗", "○"],
  ["회원 내보내기·다시 허용", "✗", "✗", "○"],
  ["모임 탈퇴", "○", "○", "생성자를 넘긴 뒤"],
];

/**
 * 모임 회원 목록. 만든 사람만 모임 운영자 임명·회수와 생성자 넘기기를 한다 (근거는 서버, 다른 사람에게는 버튼이 없다).
 * 역할은 글자 배지로 보이고, 바뀐 결과는 role=status 로 알린다.
 */
function MemberList({ clubId, manage }: { clubId: string; manage: boolean }) {
  const [club, setClub] = useState<Club | null>(null);
  const [members, setMembers] = useState<ClubMember[] | null>(null);
  const [bans, setBans] = useState<ClubBan[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [status, setStatus] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(
    () =>
      Promise.all([
        api<Club>(`/api/clubs/${clubId}`),
        api<ClubMember[]>(`/api/clubs/${clubId}/members`),
      ])
        .then(async ([c, m]) => {
          // 내보낸 회원 목록은 만든 사람만 볼 수 있다
          const banned = manage && c.data.mine ? (await api<ClubBan[]>(`/api/clubs/${clubId}/bans`)).data : [];
          setClub(c.data);
          setMembers(m.data);
          setBans(banned);
          setError(null);
        })
        .catch((e: unknown) => setError(errorMessage(e))),
    [clubId, manage],
  );
  useEffect(() => {
    load();
  }, [load]);

  async function act(run: () => Promise<unknown>, done: string) {
    setBusy(true);
    try {
      await run();
      setStatus(done);
    } catch (e) {
      setStatus(errorMessage(e));
    }
    setBusy(false);
    await load();
  }

  function transfer(m: ClubMember) {
    if (
      !window.confirm(
        `'${m.label}' 님에게 모임 생성자를 넘길까요? 넘긴 뒤에는 모임 운영자로 남고, 임명·회수·삭제는 새 생성자가 해요.`,
      )
    )
      return;
    void act(
      () =>
        api(`/api/clubs/${clubId}/transfer`, {
          method: "POST",
          body: { accountId: m.accountId },
        }),
      `${m.label} 님에게 생성자를 넘겼어요.`,
    );
  }

  function remove(m: ClubMember) {
    if (!window.confirm(`'${m.label}' 님을 모임에서 내보낼까요? 다시 허용하기 전까지는 다시 가입할 수 없어요.`)) return;
    void act(
      () => api(`/api/clubs/${clubId}/members/${m.accountId}`, { method: "DELETE" }),
      `${m.label} 님을 모임에서 내보냈어요.`,
    );
  }

  if (error) {
    return (
      <>
        <p role="alert">{error}</p>
        <button type="button" className="secondary" onClick={() => void load()}>
          다시 시도
        </button>{" "}
        <Link href={`/clubs/${clubId}`} className="link">
          모임 소개로
        </Link>
      </>
    );
  }
  if (!club || !members) return <p>불러오는 중…</p>;
  const creator = club.mine && manage;

  return (
    <>
      <Link href={`/clubs/${clubId}`} className="link">
        ← {club.name}
      </Link>
      <h1>{manage ? "권한 관리" : `회원 ${members.length}명`}</h1>
      {manage && (
        <div className="table-scroll role-table">
          <table>
            <caption className="meta">역할별로 할 수 있는 일 (서버가 요청마다 지금 역할로 다시 확인해요)</caption>
            <thead>
              <tr>
                <th scope="col">기능</th>
                <th scope="col">회원</th>
                <th scope="col">모임 운영자</th>
                <th scope="col">만든 사람</th>
              </tr>
            </thead>
            <tbody>
              {CAPABILITIES.map(([what, ...cells]) => (
                <tr key={what}>
                  <th scope="row">{what}</th>
                  {cells.map((c, i) => (
                    <td key={i}>{c}</td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      {manage && !club.mine && <p className="meta">임명·회수와 생성자 넘기기는 만든 사람만 할 수 있어요.</p>}
      <p role="status" className="sr-only-when-empty">
        {status}
      </p>
      {creator && (
        <p className="meta">
          만든 사람만 모임 운영자를 임명·회수하고 생성자를 넘기거나 회원을 내보낼 수 있어요.
        </p>
      )}
      <ul className="member-list">
        {members.map((m) => (
          <li
            key={m.accountId}
            className="member-row"
            data-testid="club-member"
          >
            <strong>{m.label}</strong>
            <span
              className={m.role === "MANAGER" ? "badge confirmed" : "badge"}
            >
              {memberRoleLabel(m)}
            </span>
            <span className="meta">가입 {formatSeoul(m.joinedAt)}</span>
            {creator && !m.creator && (
              <span className="member-actions">
                {m.role === "MEMBER" ? (
                  <button
                    type="button"
                    className="secondary"
                    disabled={busy}
                    onClick={() =>
                      void act(
                        () =>
                          api(`/api/clubs/${clubId}/managers/${m.accountId}`, {
                            method: "PUT",
                          }),
                        `${m.label} 님을 모임 운영자로 임명했어요.`,
                      )
                    }
                  >
                    운영자 임명
                  </button>
                ) : (
                  <button
                    type="button"
                    className="secondary"
                    disabled={busy}
                    onClick={() =>
                      void act(
                        () =>
                          api(`/api/clubs/${clubId}/managers/${m.accountId}`, {
                            method: "DELETE",
                          }),
                        `${m.label} 님의 모임 운영자 권한을 회수했어요.`,
                      )
                    }
                  >
                    운영자 회수
                  </button>
                )}
                <button
                  type="button"
                  className="secondary"
                  disabled={busy}
                  onClick={() => transfer(m)}
                >
                  생성자 넘기기
                </button>
                <button type="button" className="danger" disabled={busy} onClick={() => remove(m)}>
                  내보내기
                </button>
              </span>
            )}
          </li>
        ))}
      </ul>
      {creator && bans.length > 0 && (
        <section aria-labelledby="club-bans-title">
          <h2 id="club-bans-title">내보낸 회원 {bans.length}명</h2>
          <p className="meta">다시 허용하면 그 회원이 직접 다시 가입할 수 있어요.</p>
          <ul className="member-list">
            {bans.map((b) => (
              <li key={b.accountId} className="member-row" data-testid="club-ban">
                <strong>{b.label}</strong>
                <span className="meta">내보냄 {formatSeoul(b.bannedAt)}</span>
                <span className="member-actions">
                  <button
                    type="button"
                    className="secondary"
                    disabled={busy}
                    onClick={() =>
                      void act(
                        () => api(`/api/clubs/${clubId}/bans/${b.accountId}`, { method: "DELETE" }),
                        `${b.label} 님이 다시 가입할 수 있어요.`,
                      )
                    }>
                    다시 허용
                  </button>
                </span>
              </li>
            ))}
          </ul>
        </section>
      )}
    </>
  );
}
