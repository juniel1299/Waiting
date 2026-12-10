import { expect, test } from "@playwright/test";

import { ApiActor, loginInBrowser, uniqueTitle } from "./support";

// 모임 회원 내보내기: 만든 사람이 권한 관리에서 내보내면 그 회원은 다시 가입할 수 없고, '다시 허용' 뒤에는 가입할 수 있다.
test("만든 사람이 회원을 내보내고 다시 허용하면, 그 회원은 그동안 가입할 수 없다가 다시 가입한다", async ({ page, browser }) => {
  const alice = await ApiActor.login("alice");
  const operator = await ApiActor.login("operator");
  const created = await (
    await alice.post("/api/clubs", { name: uniqueTitle("내보내기 모임"), intro: "점검", place: "온라인", mode: "ONLINE" })
  ).json();
  await operator.post(`/api/operator/clubs/${created.id}/approve`, { version: created.version });
  await Promise.all([alice.dispose(), operator.dispose()]);
  const loginId = `rm_${Date.now().toString(36)}`;
  const member = await ApiActor.signup(loginId, "club-remove-1!");
  await member.post(`/api/clubs/${created.id}/join`);
  const profile = await (await member.get("/api/me/profile")).json();
  const label = (profile.nickname ?? `회원${profile.id}`) as string;
  await member.dispose();

  await loginInBrowser(page, "alice");
  await page.goto(`/clubs/${created.id}/roles`);
  const row = page.getByTestId("club-member").filter({ hasText: label });
  page.once("dialog", (dialog) => dialog.accept());
  await row.getByRole("button", { name: "내보내기" }).click();
  await expect(page.getByRole("status").filter({ hasText: `${label} 님을 모임에서 내보냈어요.` })).toBeVisible();
  await expect(row).toHaveCount(0);
  const banned = page.getByTestId("club-ban").filter({ hasText: label });
  await expect(banned).toBeVisible();

  const memberContext = await browser.newContext();
  const memberPage = await memberContext.newPage();
  await loginInBrowser(memberPage, loginId, "club-remove-1!");
  await memberPage.goto(`/clubs/${created.id}`);
  await expect(memberPage.getByText("이 모임에서 내보내져 다시 가입할 수 없어요.", { exact: false })).toBeVisible();
  await expect(memberPage.getByRole("button", { name: "가입하기" })).toHaveCount(0);

  await banned.getByRole("button", { name: "다시 허용" }).click();
  await expect(page.getByRole("status").filter({ hasText: `${label} 님이 다시 가입할 수 있어요.` })).toBeVisible();
  await expect(page.getByTestId("club-ban")).toHaveCount(0);

  await memberPage.reload();
  await memberPage.getByRole("button", { name: "가입하기" }).click();
  await expect(memberPage.getByRole("status").filter({ hasText: "모임에 가입했어요." })).toBeVisible();
  await memberContext.close();
});
