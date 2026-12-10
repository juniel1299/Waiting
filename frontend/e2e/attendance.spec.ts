import { expect, test } from "@playwright/test";

import { ApiActor, loginInBrowser, uniqueTitle } from "./support";

// 출석 체크: 시작한 회차의 명단에서 생성자가 출석을 표시하면 참가자의 내 신청에 보인다.
test("회차가 시작되면 생성자가 명단에서 출석을 표시하고, 참가자는 내 신청에서 출석을 본다", async ({ page, browser }) => {
  test.setTimeout(60_000);
  const alice = await ApiActor.login("alice");
  const title = uniqueTitle("출석 회차");
  const startsAt = new Date(Date.now() + 8_000);
  const created = await (
    await alice.post("/api/sessions", { title, startsAt: startsAt.toISOString(), location: "온라인", capacity: 3 })
  ).json();
  const bob = await ApiActor.login("bob");
  expect((await bob.reserve(created.id)).status()).toBe(201);
  await Promise.all([alice.dispose(), bob.dispose()]);

  await loginInBrowser(page, "alice");
  await page.goto(`/sessions/${created.id}/manage`);
  await expect(page.getByText("출석은 회차가 시작된 뒤에 표시할 수 있어요.")).toBeVisible();
  await page.waitForTimeout(Math.max(0, startsAt.getTime() - Date.now()) + 500);
  await page.reload();

  const select = page.getByRole("combobox", { name: /출석$/ });
  await expect(select).toHaveValue("");
  await select.selectOption({ label: "출석" });
  await expect(page.getByRole("status").filter({ hasText: "출석을 저장했어요." })).toBeVisible();
  await page.reload();
  await expect(page.getByRole("combobox", { name: /출석$/ })).toHaveValue("PRESENT");

  const bobContext = await browser.newContext();
  const bobPage = await bobContext.newPage();
  await loginInBrowser(bobPage, "bob");
  await bobPage.goto("/me/reservations");
  const card = bobPage.getByRole("listitem").filter({ hasText: title });
  await expect(card.getByTestId("attendance")).toHaveText("출석");
  await bobContext.close();
});
