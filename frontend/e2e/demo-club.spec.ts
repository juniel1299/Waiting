import { expect, test } from "@playwright/test";

// 데모 체험 모임: 체험을 시작하면 나만 보이는 체험 모임이 있고, 채팅을 보내 볼 수 있다.
test("체험 회차에서 체험 모임으로 가 채팅을 보내 볼 수 있다", async ({ page }) => {
  await page.goto("/");
  await page.getByRole("button", { name: "데모 체험하기" }).click();
  await expect(page).toHaveURL(/\/sessions\/\d+$/);

  await page.getByRole("link", { name: "체험 모임 가 보기" }).click();
  await expect(page).toHaveURL(/\/clubs$/);
  await page.getByRole("link", { name: "체험 모임 · 함께 공부해요" }).click();
  await page.getByRole("navigation", { name: "모임 안 메뉴" }).getByRole("link", { name: "채팅" }).click();
  await expect(page.getByText("체험 모임에 오신 걸 환영해요!")).toBeVisible();

  const line = `체험 인사 ${Date.now().toString(36)}`;
  await page.getByRole("textbox", { name: "메시지" }).fill(line);
  await page.getByRole("button", { name: "보내기" }).click();
  await expect(page.getByText(line)).toBeVisible();
});
