<script setup lang="ts">
import { computed, ref } from "vue";
import { useRouter, useRoute } from "vue-router";
import Button from "primevue/button";
import BookArt from "../../app/BookArt.vue";
import BrandMark from "../../app/BrandMark.vue";
import { api, message } from "../../shared/api/client";
import { useSession } from "./session";
const router = useRouter(),
  route = useRoute(),
  session = useSession();
const register = computed(() => route.path === "/register");
const username = ref(""),
  email = ref(""),
  password = ref(""),
  busy = ref(false),
  error = ref(route.query.offline ? "Нет связи с сервером" : "");
async function submit() {
  busy.value = true;
  error.value = "";
  try {
    if (register.value) {
      await api("/auth/register", "post", {
        username: username.value,
        email: email.value,
        password: password.value,
      });
      password.value = "";
      await router.replace("/login?registered=1");
      return;
    }
    await session.login(username.value, password.value);
    const next = route.query.next;
    await router.replace(
      typeof next === "string" &&
        /^\/(documents|explore|profile|tags|categories)(\/|\?|$)/.test(next)
        ? next
        : "/documents",
    );
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <div class="welcome">
    <div class="auth">
      <BrandMark />
      <form class="stack" @submit.prevent="submit">
        <h1>{{ register ? "Создать аккаунт" : "Вход в библиотеку" }}</h1>
        <label
          >{{ register ? "Имя пользователя" : "Имя пользователя или email"
          }}<input
            v-model.trim="username"
            required
            autocomplete="username"
            :minlength="register ? 3 : 1"
            :maxlength="register ? 50 : 254"
        /></label>
        <label v-if="register"
          >Email<input
            v-model.trim="email"
            required
            type="email"
            autocomplete="email"
        /></label>
        <label
          >Пароль<input
            v-model="password"
            required
            type="password"
            :autocomplete="register ? 'new-password' : 'current-password'"
        /></label>
        <p v-if="route.query.registered" role="status">
          Аккаунт создан. Введите пароль для входа.
        </p>
        <p v-if="error" role="alert">{{ error }}</p>
        <Button
          type="submit"
          :loading="busy"
          :label="register ? 'Зарегистрироваться' : 'Войти'"
        />
        <p>
          {{ register ? "Уже есть аккаунт?" : "Нет аккаунта?" }}
          <RouterLink
            :to="register ? '/login' : '/register'"
            @click="
              error = '';
              password = '';
            "
            >{{ register ? "Войти" : "Создать аккаунт" }}</RouterLink
          >
        </p>
      </form>
    </div>
    <div class="poster">
      <BookArt />
      <h2>Личная база знаний</h2>
      <p>
        Храните заметки в Markdown, находите нужное<br />и делитесь статьями с
        другими читателями.
      </p>
    </div>
  </div>
</template>
