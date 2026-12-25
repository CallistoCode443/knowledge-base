export type Named = { id: number; name: string };
export type Page<T> = {
  items: T[];
  page: number;
  size: number;
  hasNext: boolean;
};
export type Summary = {
  id: number;
  title: string;
  owner: { id: number; username: string };
  category?: Named;
  tags: string[];
  visibility: "PRIVATE" | "PUBLIC";
  updatedAt: string;
  revision: number;
};
export type Doc = Summary & {
  content: string;
  html: string;
  versionNumber: number;
};
export type Segment = { text: string; matched: boolean };
export type Hit = {
  document: Summary;
  score?: number;
  titleHighlight: Segment[];
  fragments: Segment[][];
};
export function date(value: string) {
  return new Date(value).toLocaleString("ru-RU", {
    dateStyle: "medium",
    timeStyle: "short",
  });
}
