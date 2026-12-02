import type { Metadata } from "next";
import { IBM_Plex_Sans_KR } from "next/font/google";
import { Suspense } from "react";
import { ErrorReporter } from "@/components/ErrorReporter";
import { ServerWakingNotice } from "@/components/ServerWakingNotice";
import { THEME_INIT_SCRIPT } from "@/lib/theme";
import { UiStoreProvider } from "@/lib/uiStore";

import "./globals.css";

// 한글 본문 글꼴(빌드 때 내려받아 같은 출처에서 제공). 한글 글리프는 subset 목록에 없어 미리 불러오지 않는다
const plexKr = IBM_Plex_Sans_KR({ weight: ["400", "500", "700"], display: "swap", preload: false, variable: "--font-sans" });

export const metadata: Metadata = {
  title: "다음자리",
  description: "스터디 회차 예약·대기 자동 확정과 모임 활동(게시판·채팅·사진첩)을 한곳에서",
};

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    // data-theme 은 아래 스크립트가 하이드레이션 전에 넣으므로 서버 그림과 다를 수 있다
    <html lang="ko" suppressHydrationWarning className={plexKr.variable}>
      <head>
        <script dangerouslySetInnerHTML={{ __html: THEME_INIT_SCRIPT }} />
      </head>
      <body>
        {/* 주소(usePathname)를 읽으므로 정적 렌더와 분리한다 */}
        <Suspense fallback={null}>
          <ServerWakingNotice />
        </Suspense>
        <ErrorReporter />
        <UiStoreProvider>{children}</UiStoreProvider>
      </body>
    </html>
  );
}
