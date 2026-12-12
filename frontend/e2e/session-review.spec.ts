import { expect, test } from "@playwright/test";

import { ApiActor, loginInBrowser, uniqueTitle } from "./support";

const PASSWORD = "review-pass-1!";

// 회차 후기: 출석으로 표시된 참가자가 회차 상세에서 별점과 후기를 남기면 다른 사람도 본다.
test("출석한 참가자가 회차 상세에서 후기를 남기면 평균 별점과 함께 다른 회원에게도 보인다", async ({ page, browser }) => {
  test.setTimeout(60_000);
  const memberId = `rv_${Date.now().toString(36)}${Math.floor(Math.random() * 1000)}`;
  const member = await ApiActor.signup(memberId, PASSWORD);
  const alice = await ApiActor.login("alice");
  const title = uniqueTitle("후기 회차");
  const startsAt = new Date(Date.now() + 6_000);
  const created = await (
    await alice.post("/api/sessions", { title, startsAt: startsAt.toISOString(), location: "온라인", capacity: 3 })
  ).json();
  const reservation = await (await member.reserve(created.id)).json();
  await new Promise((r) => setTimeout(r, Math.max(0, startsAt.getTime() - Date.now()) + 500));
  expect(
    (await alice.put(`/api/sessions/${created.id}/reservations/${reservation.id}/attendance`, { attendance: "PRESENT" })).status(),
  ).toBe(200);
  await Promise.all([alice.dispose(), member.dispose()]);

  await loginInBrowser(page, memberId, PASSWORD);
  await page.goto(`/sessions/${created.id}`);
  const section = page.getByRole("region", { name: "후기" });
  await section.getByLabel("별점").selectOption({ label: "★★★★★ 5점" });
  await section.getByLabel("후기 내용").fill("설명이 친절했어요");
  await section.getByRole("button", { name: "후기 남기기" }).click();
  await expect(section.getByText("설명이 친절했어요")).toBeVisible();
  await expect(section.getByText("평균 5.0점 · 1개")).toBeVisible();
  await expect(section.getByRole("button", { name: "후기 남기기" })).toHaveCount(0);

  const otherContext = await browser.newContext();
  const other = await otherContext.newPage();
  await loginInBrowser(other, "carol");
  await other.goto(`/sessions/${created.id}`);
  await expect(other.getByRole("region", { name: "후기" }).getByText("설명이 친절했어요")).toBeVisible();
  await otherContext.close();
});
