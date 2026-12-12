import { expect, test } from "@playwright/test";

import { ApiActor, loginInBrowser, uniqueTitle } from "./support";

const PASSWORD = "accept-pass-1!";
const newId = (p: string) => `${p}_${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`;

// 대기 확정 수락 기한: 대기에서 확정되면 알림과 내 신청에 수락 기한이 보이고, '참석할게요'를 누르면 기한이 사라진다.
test("대기에서 확정되면 수락 기한을 안내하고, 내 신청에서 '참석할게요'를 누르면 수락된다", async ({ page }) => {
  const holder = await ApiActor.signup(newId("ah"), PASSWORD);
  const waiterId = newId("aw");
  const waiter = await ApiActor.signup(waiterId, PASSWORD);
  const alice = await ApiActor.login("alice");
  const title = uniqueTitle("수락 회차");
  const created = await (
    await alice.post("/api/sessions", {
      title,
      startsAt: new Date(Date.now() + 3 * 24 * 3600 * 1000).toISOString(),
      location: "온라인",
      capacity: 1,
    })
  ).json();
  const held = await (await holder.reserve(created.id)).json();
  expect((await waiter.waitlist(created.id)).status()).toBe(201);
  expect((await holder.post(`/api/reservations/${held.id}/cancel`)).status()).toBe(200);
  await Promise.all([alice.dispose(), holder.dispose(), waiter.dispose()]);

  await loginInBrowser(page, waiterId, PASSWORD);
  await page.goto("/me/notifications");
  await expect(page.getByText(new RegExp(`‘${title}’ 회차가 확정됐어요\\. .+까지 내 신청에서 참석을 수락해 주세요\\.`))).toBeVisible();

  await page.goto("/me/reservations");
  const card = page.getByRole("listitem").filter({ hasText: title });
  await expect(card.getByText(/까지 참석을 수락해 주세요/)).toBeVisible();
  await card.getByRole("button", { name: `${title} 참석할게요` }).click();
  await expect(page.getByRole("status").filter({ hasText: "참석을 수락했어요." })).toBeVisible();
  await expect(card.getByRole("button", { name: `${title} 참석할게요` })).toHaveCount(0);
  await expect(card.getByText(/까지 참석을 수락해 주세요/)).toHaveCount(0);
});
