import { expect, test } from "@playwright/test";

import { ApiActor, loginInBrowser, uniqueTitle } from "./support";

const PASSWORD = "noshow-pass-1!";

// 노쇼 관리: 결석으로 표시하면 명단에 그 참가자의 결석 횟수가, 참가자의 내 신청에 내 결석 횟수가 보인다.
test("결석을 표시하면 명단에 결석 횟수가, 참가자의 내 신청에 지금까지 결석 횟수가 보인다", async ({ page, browser }) => {
  test.setTimeout(60_000);
  const memberId = `ns_${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`;
  const member = await ApiActor.signup(memberId, PASSWORD);
  const alice = await ApiActor.login("alice");
  const title = uniqueTitle("노쇼 회차");
  const startsAt = new Date(Date.now() + 8_000);
  const created = await (
    await alice.post("/api/sessions", { title, startsAt: startsAt.toISOString(), location: "온라인", capacity: 3 })
  ).json();
  expect((await member.reserve(created.id)).status()).toBe(201);
  await Promise.all([alice.dispose(), member.dispose()]);

  await loginInBrowser(page, "alice");
  await page.goto(`/sessions/${created.id}/manage`);
  const row = page.getByRole("row").filter({ hasText: memberId });
  await expect(row.getByRole("cell", { name: "0회" })).toBeVisible();
  await page.waitForTimeout(Math.max(0, startsAt.getTime() - Date.now()) + 500);
  await page.reload();
  await row.getByRole("combobox", { name: /출석$/ }).selectOption({ label: "결석" });
  await expect(row.getByRole("cell", { name: "1회" })).toBeVisible();

  const memberContext = await browser.newContext();
  const memberPage = await memberContext.newPage();
  await loginInBrowser(memberPage, memberId, PASSWORD);
  await memberPage.goto("/me/reservations");
  await expect(memberPage.getByRole("listitem").filter({ hasText: title }).getByTestId("attendance")).toHaveText("결석");
  await expect(memberPage.getByText("지금까지 결석 1회")).toBeVisible();
  await memberContext.close();
});
