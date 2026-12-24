import { createRouter, createWebHistory } from "vue-router";
import WorkspaceLayout from "./WorkspaceLayout.vue";
export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/", component: WorkspaceLayout },
    { path: "/:pathMatch(.*)*", redirect: "/" },
  ],
});
