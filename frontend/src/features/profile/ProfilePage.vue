<script setup lang="ts">
import { ref } from "vue";
import { useRouter } from "vue-router";
import { useSession, type Profile } from "../auth/session";
import { api, message } from "../../shared/api/client";
const session = useSession(),
  router = useRouter();
const username = ref(session.user!.username),
  current = ref(""),
  password = ref(""),
  error = ref(""),
  notice = ref("");
async function save(action: string) {
  error.value = notice.value = "";
  try {
    if (action === "name") {
      session.user = await api<Profile>("/users/me", "patch", {
        username: username.value,
      });
      notice.value = "Имя обновлено";
      return;
    }
    if (action === "password") {
      await api("/users/me/password", "put", {
        currentPassword: current.value,
        newPassword: password.value,
      });
      session.clear();
      session.notify();
    } else await session.logout(true);
    await router.replace("/login");
  } catch (e) {
    error.value = message(e);
  }
}
</script>
<template>
  <h1>Профиль</h1>
  <section class="panel stack narrow">
    <p>{{ session.user?.email }}</p>
    <form class="stack" @submit.prevent="save('name')">
      <label
        >Имя пользователя<input
          v-model.trim="username"
          minlength="3"
          maxlength="50"
          required /></label
      ><button>Сохранить имя</button>
    </form>
    <p v-if="notice" role="status">{{ notice }}</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <hr />
    <form class="stack" @submit.prevent="save('password')">
      <h2>Смена пароля</h2>
      <label
        >Текущий пароль<input
          v-model="current"
          required
          type="password"
          autocomplete="current-password" /></label
      ><label
        >Новый пароль<input
          v-model="password"
          required
          type="password"
          autocomplete="new-password" /></label
      ><small>После смены пароля войдите заново на всех устройствах.</small
      ><button>Сменить пароль</button>
    </form>
    <button class="danger" @click="save('all')">
      Выйти на всех устройствах
    </button>
  </section>
</template>
