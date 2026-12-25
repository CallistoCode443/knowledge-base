export function formData(
  title: string,
  content: string,
  categoryId: number | null,
  tags: string[],
  revision?: number,
) {
  const editing = revision !== undefined;
  return {
    title: title.trim() || undefined,
    content,
    categoryId,
    tags: editing || tags.length ? tags : undefined,
    revision,
  };
}
