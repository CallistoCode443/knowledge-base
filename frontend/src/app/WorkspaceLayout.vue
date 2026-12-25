<script setup lang="ts">
import { ref } from "vue";
import { useRouter } from "vue-router";
import { useSession } from "../features/auth/session";
import { message } from "../shared/api/client";
import BrandMark from "./BrandMark.vue";
const session = useSession(),
  router = useRouter(),
  error = ref("");
const links = [
  ["/documents", "Мои документы", "M5 3h10l4 4v14H5Z M14 3v5h5M9 12h6m-6 4h6"],
  [
    "/explore",
    "Общая библиотека",
    "M12 2a10 10 0 1 0 0 20 10 10 0 1 0 0-20M2 12h20M12 2q-9 10 0 20 9-10 0-20",
  ],
  [
    "/categories",
    "Категории",
    "M2 6q0-2 2-2h6l2 3h8q2 0 2 2v9q0 2-2 2H4q-2 0-2-2Z",
  ],
  ["/tags", "Теги", "M3 3h9l10 10-9 9L3 12Z M8 8h.1"],
];
async function logout() {
  try {
    await session.logout();
    await router.replace("/login");
  } catch (e) {
    error.value = message(e);
  }
}
</script>
<template>
  <div v-if="session.user">
    <header>
      <BrandMark />
      <div class="row">
        <RouterLink class="account" to="/profile"
          ><b>{{ session.user.username[0]?.toUpperCase() }}</b
          ><span>{{ session.user.username }}</span></RouterLink
        ><button class="ghost" @click="logout">Выйти</button>
      </div>
    </header>
    <div class="workspace">
      <aside>
        <nav>
          <RouterLink
            v-for="[path, label, icon] in links"
            :key="path"
            :to="path"
            :class="{
              active:
                $route.path === path ||
                (path === '/documents' &&
                  $route.path.startsWith('/documents/')),
            }"
            ><svg
              width="20"
              height="20"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.8"
              stroke-linejoin="round"
              stroke-linecap="round"
            >
              <path :d="icon" /></svg
            >{{ label }}</RouterLink
          >
        </nav>
      </aside>
      <main>
        <p v-if="error" role="alert">{{ error }}</p>
        <RouterView :key="$route.path" />
      </main>
    </div>
  </div>
</template>
