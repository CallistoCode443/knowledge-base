import { expect, it } from "vitest";
import { formData } from "./form";
it("не затирает метаданные Markdown пустыми значениями при создании", () => {
  const content = "---\ntitle: Note\n---\n# Test";
  expect(JSON.parse(JSON.stringify(formData(" ", content, null, [])))).toEqual({
    content,
    categoryId: null,
  });
});
it("передаёт очищенные связи и нулевую ревизию при редактировании", () => {
  expect(formData(" Test ", "x", null, [], 0)).toEqual({
    title: "Test",
    content: "x",
    categoryId: null,
    tags: [],
    revision: 0,
  });
});
