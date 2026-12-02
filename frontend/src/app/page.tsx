"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect } from "react";

import { BrandMark } from "@/components/BrandMark";
import { SeatQueueMotion } from "@/components/SeatQueueMotion";
import { ThemeToggle } from "@/components/ThemeToggle";
import { DemoStartButton } from "@/components/DemoStartButton";
import { api, type Me } from "@/lib/api";

/** 회원가입 뒤 쓸 수 있는 기능(첫 화면 소개용). 데모 체험은 회차 예약 흐름만 만든다. */
const FEATURES = [
  { title: "회차 예약", text: "예약·대기·취소, 빈자리가 나면 순서대로 자동 확정. 직접 회차를 열고 정원도 관리해요" },
  { title: "모임", text: "모임을 만들어 승인받고 회원을 모아요. 만든 사람·운영자·회원 역할로 권한을 나눠요" },
  { title: "모임 채팅·사진첩", text: "회원끼리만 대화하고 사진을 나눠요. 사진은 촬영 위치 정보를 지워 저장해요" },
  { title: "게시판·알림", text: "글·댓글·답글·추천·멘션, 내 글에 반응이 오면 알림함으로 알려 줘요" },
  { title: "프로필·즐겨찾기", text: "소개·관심 태그, 관심 회차·모임 즐겨찾기, 카카오·네이버 계정 연결" },
];

/**
 * 소개와 데모 체험·로그인 입구를 바로 보여준다. 서버가 깨는 중이어도 로그인 확인을 기다리지 않고,
 * 확인 응답이 로그인 상태면 그때 역할별 첫 화면으로 보낸다.
 */
export default function Home() {
  const router = useRouter();

  useEffect(() => {
    let active = true;
    api<Me>("/api/auth/me")
      .then(({ data }) => active && router.replace(data.role === "OPERATOR" ? "/operator" : "/sessions"))
      .catch(() => {
        // 로그인 전(401)이거나 서버 오류: 입구를 그대로 둔다
      });
    return () => {
      active = false;
    };
  }, [router]);

  return (
    <main className="container home">
      <div className="page-tools">
        <ThemeToggle />
      </div>
      <h1>
        <BrandMark />
        다음자리
      </h1>
      <p>
        스터디 회차 예약부터 모임 활동까지 한곳에서. 정원이 찬 회차는 대기를 걸어 두면 빈자리가 생길 때 순서대로 자동
        확정되고, 모임에서는 게시판·채팅·사진첩으로 함께 공부해요.
      </p>
      <p className="meta">가입 없이 나만의 샘플 회차로 예약 대기 → 자동 확정을 직접 눌러 볼 수 있어요.</p>
      <SeatQueueMotion />
      <ol className="flow" aria-label="체험 흐름">
        <li>
          <strong>대기 신청</strong>
          <span>마감된 회차에 줄을 서요</span>
        </li>
        <li>
          <strong>빈자리 발생</strong>
          <span>확정자가 취소해요</span>
        </li>
        <li>
          <strong>예약 확정</strong>
          <span>첫 대기자가 자동으로, 새로고침 없이</span>
        </li>
      </ol>
      <section className="demo-action" aria-label="데모 체험">
        <DemoStartButton />
      </section>
      <Link href="/tour" className="link">
        1분 시연 보기 (영상·화면)
      </Link>
      <section className="home-features" aria-labelledby="home-features-title">
        <h2 id="home-features-title">가입하면 함께 쓸 수 있어요</h2>
        <ul className="feature-list">
          {FEATURES.map((f) => (
            <li key={f.title}>
              <strong>{f.title}</strong>
              <span>{f.text}</span>
            </li>
          ))}
        </ul>
        <p className="meta">체험 중에는 모임·게시판을 보기만 할 수 있어요. 글쓰기·가입·채팅은 회원가입 뒤에 할 수 있어요.</p>
      </section>
      <p className="auth-links">
        계정이 있나요?{" "}
        <Link href="/login" className="link">
          로그인
        </Link>{" "}
        ·{" "}
        <Link href="/signup" className="link">
          회원가입
        </Link>
      </p>
    </main>
  );
}
