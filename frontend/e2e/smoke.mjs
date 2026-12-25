import { chromium, expect } from "@playwright/test";
const baseURL = process.env.MVP_URL || "http://127.0.0.1:8081";
const browser = await chromium.launch();
const run = Date.now().toString();
const name = "Orchid" + run;
const button = (p, label) =>
  p.getByRole("button", { name: label, exact: true });
const link = (p, label) => p.getByRole("link", { name: label, exact: true });
async function register(role) {
  const ctx = await browser.newContext({ baseURL });
  const p = await ctx.newPage();
  p.setDefaultTimeout(7500);
  p.on("pageerror", (err) => console.error(err.message));
  p.on("dialog", (d) => d.accept());
  p.on("response", (r) => {
    if (r.status() >= 400 && r.status() !== 401)
      console.log(r.status(), new URL(r.url()).pathname);
  });
  await p.goto("/register");
  const username = role + run;
  await p.getByLabel("Имя пользователя").fill(username);
  await p.getByLabel("Email").fill(username + "@example.com");
  await p.getByLabel("Пароль").fill("Test_" + run);
  await button(p, "Зарегистрироваться").click();
  await expect(button(p, "Войти")).toBeVisible();
  await p
    .getByLabel("Имя пользователя или email")
    .fill(role === "Owner" ? username : username + "@example.com");
  await p.getByLabel("Пароль").fill("Test_" + run);
  await button(p, "Войти").click();
  await expect(
    p.getByRole("heading", { name: "Моя библиотека" }),
  ).toBeVisible();
  return p;
}
try {
  const a = await register("Owner");
  const b = await register("Reader");
  console.log("sessions");
  await a.locator("input[type=file]").setInputFiles({
    name: "note.md",
    mimeType: "text/markdown",
    buffer: Buffer.from(
      "---\ntitle: " +
        name +
        "\ncategory: Work\ntags: [vue]\n---\n**Spring** заметка",
    ),
  });
  await expect(a.locator("article strong")).toHaveText("Spring");
  const url = a.url();
  const dialog = a.getByRole("dialog", { name: "Опубликовать документ?" });
  await button(a, "Опубликовать").click();
  await expect(dialog).toContainText(name);
  await button(dialog, "Отмена").click();
  await expect(dialog).toBeHidden();
  await button(a, "Опубликовать").click();
  await button(dialog, "Опубликовать").click();
  await expect(dialog).toBeHidden();
  await expect(button(a, "Снять с публикации")).toBeVisible();
  await link(b, "Общая библиотека").click();
  await expect(async () => {
    await b.getByRole("searchbox").fill("wrong");
    await b.getByRole("searchbox").fill(name);
    await expect(b.locator("article h2 mark")).toHaveText(name, {
      timeout: 1500,
    });
  }).toPass({ timeout: 15000 });
  await link(b, name).click();
  await expect(b.locator("article strong")).toHaveText("Spring");
  await expect(link(b, "Редактировать")).toHaveCount(0);
  console.log("import publish search");
  const tab = await a.context().newPage();
  await tab.goto(url + "/edit");
  await tab.locator("textarea").fill("черновик");
  await link(a, "Редактировать").click();
  await a.locator("textarea").fill("**Edited**");
  await button(a, "Предпросмотр").click();
  await expect(a.locator("article strong")).toHaveText("Edited");
  await button(a, "Сохранить").click();
  await expect(a).toHaveURL(url);
  await expect(a.locator("article strong")).toHaveText("Edited");
  const conflict = tab.waitForResponse((r) => r.request().method() === "PUT");
  await button(tab, "Сохранить").click();
  expect((await conflict).status()).toBe(409);
  await expect(tab.getByRole("alert")).toBeVisible();
  await expect(tab.locator("textarea")).toHaveValue("черновик");
  await tab.close();
  await link(a, "История").click();
  await a.getByRole("button", { name: /№ 1 ·/ }).click();
  await button(a, "Восстановить").click();
  await expect(a.locator("article strong")).toHaveText("Spring");
  await button(a, "Снять с публикации").click();
  await expect(button(a, "Опубликовать")).toBeVisible();
  await b.reload();
  await expect(b.getByRole("alert")).toBeVisible();
  await expect(b.locator("article")).toHaveCount(0);
  console.log("conflict history unpublish");
  await a.goto("/documents/new");
  await a.getByLabel("Название").fill("Second");
  await a.locator("textarea").fill("Note");
  await a.getByPlaceholder("Введите тег и нажмите Enter").fill("Java");
  await button(a, "Сохранить").click();
  await expect(a.locator(".chip")).toHaveText("java");
  await button(a, "Удалить").click();
  await expect(
    a.getByRole("heading", { name: "Моя библиотека" }),
  ).toBeVisible();
  await a.setViewportSize({ width: 375, height: 760 });
  await expect(link(a, name)).toBeVisible();
  expect(await a.evaluate(() => document.documentElement.scrollWidth)).toBe(
    375,
  );
  await a.route("**/api/v1/search?**", (route) =>
    route.fulfill({
      status: 503,
      json: { detail: "Поиск временно недоступен." },
    }),
  );
  await a.getByRole("searchbox").fill("offline");
  await expect(a.getByRole("alert")).toHaveText("Поиск временно недоступен.");
  await a.unroute("**/api/v1/search?**");
  await a.route("**/api/v1/search?**", (route) =>
    route.fulfill({ json: { items: [], hasNext: true, page: 0, size: 20 } }),
  );
  await a.getByRole("searchbox").fill("stale");
  await expect(button(a, "Далее")).toBeEnabled();
  await a.unroute("**/api/v1/search?**");
  await a.goto("/categories");
  await a.getByLabel("Название").fill("Категория");
  await button(a, "Добавить").click();
  await expect(link(a, "Категория")).toBeVisible();
  await a.goto("/tags");
  await expect(link(a, "vue")).toBeVisible();
  await a.goto("/profile");
  await a.getByLabel("Имя пользователя").fill("Edited" + run);
  await button(a, "Сохранить имя").click();
  await expect(a.getByText("Имя обновлено")).toBeVisible();
  const second = await a.context().newPage();
  await second.goto("/documents");
  await expect(link(second, name)).toBeVisible();
  await a.context().clearCookies({ name: "kb_access_token" });
  let refreshes = 0;
  a.context().on("request", (r) => {
    if (r.url().endsWith("/auth/refresh")) refreshes++;
  });
  await Promise.all([a.reload(), second.reload()]);
  await expect(link(second, name)).toBeVisible();
  await expect(button(a, "Выйти")).toBeVisible();
  expect(refreshes).toBe(1);
  await button(a, "Выйти").click();
  await expect(button(second, "Войти")).toBeVisible();
  await expect(button(a, "Войти")).toBeVisible();
  console.log("create delete mobile logout");
} finally {
  await browser.close();
}
