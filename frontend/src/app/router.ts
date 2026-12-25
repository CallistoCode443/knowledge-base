import { createRouter, createWebHistory } from "vue-router";
import WorkspaceLayout from "./WorkspaceLayout.vue";
import { useSession } from "../features/auth/session";
import { onExpired } from "../shared/api/client";
const auth = () => import("../features/auth/AuthPage.vue");
const library = () => import("../features/search/LibraryPage.vue");
const catalog = () => import("../features/catalog/CatalogPage.vue");
const editor = () => import("../features/documents/EditorPage.vue");
export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/login", component: auth },
    { path: "/register", component: auth },
    {
      path: "/",
      component: WorkspaceLayout,
      children: [
        { path: "", redirect: "/documents" },
        { path: "documents", component: library },
        { path: "explore", component: library },
        { path: "documents/new", component: editor },
        { path: "documents/:id/edit", component: editor },
        {
          path: "documents/:id",
          component: () => import("../features/documents/DocumentPage.vue"),
        },
        {
          path: "documents/:id/versions",
          component: () => import("../features/documents/HistoryPage.vue"),
        },
        { path: "tags", component: catalog },
        { path: "categories", component: catalog },
        {
          path: "profile",
          component: () => import("../features/profile/ProfilePage.vue"),
        },
      ],
    },
    { path: "/:pathMatch(.*)*", redirect: "/documents" },
  ],
  scrollBehavior: () => ({ top: 0 }),
});
router.beforeEach(async (to) => {
  const session = useSession();
  const guest = ["/login", "/register"].includes(to.path);
  try {
    await session.init();
  } catch {
    if (!session.checked && !guest) return "/login?offline=1";
  }
  if (!session.user && !guest)
    return { path: "/login", query: { next: to.fullPath } };
  if (session.user && guest) return "/documents";
});
onExpired(() => {
  useSession().clear();
  if (router.currentRoute.value.matched.length) void router.replace("/login");
});
window.addEventListener("storage", (e) => {
  if (e.key === "kb-session") location.reload();
});
