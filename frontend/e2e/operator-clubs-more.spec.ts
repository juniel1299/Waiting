import { expect, test } from "@playwright/test";

import { ApiActor, loginInBrowser, uniqueTitle } from "./support";

// 운영자 모임 승인: 승인 대기가 50개를 넘으면 '더 보기'로 다음 신청을 이어 불러온다 (먼저 낸 순).
test("승인 대기가 50개를 넘으면 '더 보기'로 나중에 낸 신청까지 보고 승인한다", async ({ page }) => {
  test.setTimeout(90_000);
  const operator = await ApiActor.login("operator");
  const bob = await ApiActor.login("bob");
  const pending = (await (await operator.get("/api/operator/clubs?status=PENDING&size=1")).json()).totalElements as number;
  // 채움 신청으로 승인 대기를 51개 이상 만든 뒤, 확인할 신청을 가장 나중에 낸다
  const fillers: { id: number }[] = [];
  for (let i = pending; i < 51; i++) {
    fillers.push(await (await bob.post("/api/clubs", { name: uniqueTitle("채움"), intro: "소개", place: "온라인", mode: "ONLINE" })).json());
  }
  const name = uniqueTitle("늦게 낸 모임");
  await bob.post("/api/clubs", { name, intro: "소개", place: "온라인", mode: "ONLINE" });

  try {
    await loginInBrowser(page, "operator");
    await page.goto("/operator/clubs");
    await expect(page.getByTestId("pending-club")).toHaveCount(50);
    const target = page.getByTestId("pending-club").filter({ hasText: name });
    await expect(target).toHaveCount(0);

    await page.getByRole("button", { name: /더 보기/ }).click();
    await expect(target).toBeVisible();
    await target.getByRole("button", { name: "승인" }).click();
    await expect(page.getByRole("status").filter({ hasText: "승인했어요" })).toBeVisible();
    await expect(page.getByTestId("pending-club").filter({ hasText: name })).toHaveCount(0);
  } finally {
    // 채움 신청은 취소해 다음 실행의 승인 대기에 쌓이지 않게 한다
    for (const filler of fillers) await bob.post(`/api/clubs/${filler.id}/cancel`);
    await Promise.all([operator.dispose(), bob.dispose()]);
  }
});
