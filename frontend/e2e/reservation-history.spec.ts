import { expect, test, type Page } from "@playwright/test";

import { ApiActor, loginInBrowser, uniqueTitle } from "./support";

// 예약 변경 이력: 대기 신청 → 다른 참가자 취소 → 자동 확정(새로고침 없이) → 내 신청의 '변경 이력'에서 시간순 확인,
// 회차 관리 명단의 이력, 취소한 신청의 이력, 실패·다시 시도, 모바일·다크 모드.
const TIME = /^\d{1,2}\. \d{1,2}\. \d{2}:\d{2}$/;

async function fullSession(title: string) {
  const operator = await ApiActor.login("operator");
  const sessionId = await operator.createSession(title, 1);
  await operator.dispose();
  const bob = await ApiActor.login("bob");
  const held = await (await bob.reserve(sessionId)).json();
  return { sessionId, bob, heldId: held.id as number };
}

function historyEntries(page: Page, label: string) {
  return page.getByRole("region", { name: `${label} 변경 이력` }).getByRole("listitem");
}

test("대기 신청 → 다른 참가자 취소 → 자동 확정 뒤, 내 신청에서 변경 이력을 시간순으로 본다", async ({ page }) => {
  const title = uniqueTitle("이력 대기");
  const { sessionId, bob, heldId } = await fullSession(title);
  try {
    await loginInBrowser(page, "alice");
    await page.goto(`/sessions/${sessionId}`);
    await page.getByRole("button", { name: "대기 신청" }).click();
    await expect(page.getByTestId("my-reservation")).toHaveText("대기 1번");
    expect((await bob.cancel(heldId)).status()).toBe(200);
    // 기존 상세 자동 갱신으로 새로고침 없이 확정
    await expect(page.getByTestId("my-reservation")).toHaveText("예약 확정", { timeout: 15_000 });

    await page.goto("/me/reservations");
    const card = page.locator(".cards .card").filter({ hasText: title });
    const toggle = card.getByRole("button", { name: `${title} 변경 이력` });
    await expect(toggle).toHaveAttribute("aria-expanded", "false");
    await toggle.click();
    await expect(toggle).toHaveAttribute("aria-expanded", "true");
    const entries = historyEntries(page, title);
    await expect(entries).toHaveCount(2);
    await expect(entries.nth(0).locator("span")).toHaveText("대기 신청");
    await expect(entries.nth(1).locator("span")).toHaveText("취소 자리 배정으로 예약 확정");
    await expect(entries.nth(0).locator("time")).toHaveText(TIME);

    // 상세로 갔다가 돌아와도 내 신청이 그대로 보인다(기존 상세 복귀 동작)
    await card.getByRole("link", { name: title, exact: true }).click();
    await expect(page).toHaveURL(new RegExp(`/sessions/${sessionId}$`));
    await page.goBack();
    await expect(page.locator(".cards .card").filter({ hasText: title }).getByTestId("reservation-status")).toHaveText("예약 확정");
  } finally {
    await bob.dispose();
  }
});

test("회차 관리 명단에서 신청별 변경 이력을 열고 닫는다", async ({ page }) => {
  const title = uniqueTitle("이력 관리");
  const { sessionId, bob, heldId } = await fullSession(title);
  const alice = await ApiActor.login("alice");
  try {
    await alice.waitlist(sessionId);
    await bob.cancel(heldId);
    await loginInBrowser(page, "operator");
    await page.goto(`/sessions/${sessionId}/manage`);
    const row = page.getByRole("row").filter({ hasText: "alice" });
    const toggle = row.getByRole("button", { name: "앨리스 변경 이력" });
    await toggle.click();
    const entries = historyEntries(page, "앨리스");
    await expect(entries).toHaveCount(2);
    await expect(entries.nth(1).locator("span")).toHaveText("취소 자리 배정으로 예약 확정");
    await toggle.click();
    await expect(page.getByRole("region", { name: "앨리스 변경 이력" })).toHaveCount(0);
  } finally {
    await alice.dispose();
    await bob.dispose();
  }
});

test("취소한 신청도 '취소한 신청'에서 키보드로 펼쳐 이력을 본다", async ({ page }) => {
  const title = uniqueTitle("이력 취소");
  const operator = await ApiActor.login("operator");
  const sessionId = await operator.createSession(title, 2);
  await operator.dispose();
  const alice = await ApiActor.login("alice");
  try {
    const mine = await (await alice.reserve(sessionId)).json();
    await alice.cancel(mine.id);
    await loginInBrowser(page, "alice");
    await page.goto("/me/reservations");
    const open = page.getByRole("button", { name: /취소한 신청 \d+개 보기/ });
    await open.focus();
    await page.keyboard.press("Enter");
    const card = page.locator("#cancelled-list .card").filter({ hasText: title });
    await expect(card).toContainText("취소됨");
    const toggle = card.getByRole("button", { name: `${title} 변경 이력` });
    await toggle.focus();
    await page.keyboard.press("Enter");
    const entries = historyEntries(page, title);
    await expect(entries.locator("span")).toHaveText(["예약 확정", "본인이 예약 취소"]);
  } finally {
    await alice.dispose();
  }
});

test("이력 조회가 실패하면 안내와 다시 시도, 375px 다크 모드에서도 넘치지 않는다", async ({ page }) => {
  const title = uniqueTitle("이력 실패");
  const operator = await ApiActor.login("operator");
  const sessionId = await operator.createSession(title, 2);
  await operator.dispose();
  const alice = await ApiActor.login("alice");
  try {
    await alice.reserve(sessionId);
    await page.setViewportSize({ width: 375, height: 812 });
    await page.emulateMedia({ colorScheme: "dark" });
    await loginInBrowser(page, "alice");
    // '다시 시도'를 누르기 전까지는 실패시킨다(개발 모드의 effect 두 번 실행에도 같은 결과)
    let failing = true;
    await page.route("**/api/reservations/*/history", (route) =>
      failing
        ? route.fulfill({ status: 500, contentType: "application/json", body: JSON.stringify({ code: "INTERNAL_ERROR", message: "잠시 후 다시 시도해 주세요." }) })
        : route.continue(),
    );
    await page.goto("/me/reservations");
    const card = page.locator(".cards .card").filter({ hasText: title });
    await card.getByRole("button", { name: `${title} 변경 이력` }).click();
    const region = page.getByRole("region", { name: `${title} 변경 이력` });
    await expect(region.getByRole("alert")).toContainText("변경 이력을 불러오지 못했어요");
    failing = false;
    await region.getByRole("button", { name: "다시 시도" }).click();
    await expect(historyEntries(page, title).locator("span")).toHaveText(["예약 확정"]);
    expect(await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth)).toBeLessThanOrEqual(0);
  } finally {
    await alice.dispose();
  }
});
