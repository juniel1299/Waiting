import { expect, test } from "@playwright/test";

import { ApiActor, loginInBrowser, uniqueTitle } from "./support";

// 모임 회차: 만든 사람이 모임 안 '회차' 탭에서 회차를 열고, 모임 회원은 예약하고, 회원이 아니면 가입 안내를 본다.
test("모임 안 '회차' 탭에서 모임 회차를 열면 회원은 예약하고, 회원이 아니면 예약 대신 모임 가입 안내를 본다", async ({
  page,
  browser,
}) => {
  const alice = await ApiActor.login("alice");
  const operator = await ApiActor.login("operator");
  const clubName = uniqueTitle("회차 모임");
  const created = await (
    await alice.post("/api/clubs", { name: clubName, intro: "모임 회차 점검", place: "온라인", mode: "ONLINE" })
  ).json();
  await operator.post(`/api/operator/clubs/${created.id}/approve`, { version: created.version });
  const bob = await ApiActor.login("bob");
  await bob.post(`/api/clubs/${created.id}/join`);
  await Promise.all([alice.dispose(), operator.dispose(), bob.dispose()]);

  await loginInBrowser(page, "alice");
  await page.goto(`/clubs/${created.id}`);
  await page.getByRole("navigation", { name: "모임 안 메뉴" }).getByRole("link", { name: "회차" }).click();
  await expect(page).toHaveURL(new RegExp(`/clubs/${created.id}/sessions$`));
  const title = uniqueTitle("모임 정기 모임");
  await page.getByLabel("제목").fill(title);
  await page.getByLabel("시작 일시 (서울)").fill("2031-05-03T14:00");
  await page.getByLabel("장소").fill("모임방");
  await page.getByLabel("정원").fill("5");
  await page.getByRole("button", { name: "모임 회차 만들기" }).click();
  await expect(page.getByRole("status").filter({ hasText: "회차를 등록했어요." })).toBeVisible();
  const link = page.getByRole("link", { name: title });
  await expect(link).toBeVisible();
  const sessionPath = new URL(await link.evaluate((a) => (a as HTMLAnchorElement).href)).pathname;

  const bobContext = await browser.newContext();
  const bobPage = await bobContext.newPage();
  await loginInBrowser(bobPage, "bob");
  await bobPage.goto("/me/notifications");
  await bobPage
    .getByRole("listitem")
    .filter({ hasText: `‘${clubName}’ 모임에 새 회차가 열렸어요: ‘${title}’` })
    .getByRole("button", { name: "열기" })
    .click();
  await expect(bobPage).toHaveURL(new RegExp(`${sessionPath}$`));
  await bobPage.goto(sessionPath);
  await expect(bobPage.getByText(clubName)).toBeVisible();
  await bobPage.getByRole("button", { name: "예약하기" }).click();
  await expect(bobPage.getByTestId("my-reservation")).toHaveText("예약 확정");
  await bobContext.close();

  const carolContext = await browser.newContext();
  const carolPage = await carolContext.newPage();
  await loginInBrowser(carolPage, "carol");
  await carolPage.goto(sessionPath);
  await expect(carolPage.getByText(`‘${clubName}’ 모임 회원만 예약할 수 있어요.`, { exact: false })).toBeVisible();
  await expect(carolPage.getByRole("button", { name: "예약하기" })).toHaveCount(0);
  await carolPage.getByRole("link", { name: "모임 보러 가기" }).click();
  await expect(carolPage).toHaveURL(new RegExp(`/clubs/${created.id}$`));
  await carolContext.close();
});
