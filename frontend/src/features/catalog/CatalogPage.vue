<script setup lang="ts">
import { ref, onMounted } from "vue";
import { useRoute } from "vue-router";
import type { Named } from "../../shared/types";
import { api, message } from "../../shared/api/client";
const path = useRoute().path,
  tags = path === "/tags";
const rows = ref<Named[]>([]),
  name = ref(""),
  error = ref(""),
  pending = ref(false),
  editing = ref<number>();
async function run(action = "load", id?: number) {
  if (pending.value) return;
  if (action === "delete" && !confirm("Удалить запись? Документы сохранятся."))
    return;
  pending.value = true;
  error.value = "";
  try {
    if (action === "delete") await api(path + "/" + id, "delete");
    if (action === "save")
      await api(
        editing.value ? path + "/" + editing.value : path,
        editing.value ? "patch" : "post",
        { name: name.value },
      );
    reset();
    rows.value = await api<Named[]>(path);
  } catch (e) {
    error.value = message(e);
  } finally {
    pending.value = false;
  }
}
function reset() {
  editing.value = undefined;
  name.value = "";
}
onMounted(() => run());
</script>
<template>
  <h1>{{ tags ? "Теги" : "Категории" }}</h1>
  <section class="panel stack">
    <form class="row" @submit.prevent="run('save')">
      <input
        v-model.trim="name"
        class="grow"
        :maxlength="tags ? 50 : 100"
        required
        aria-label="Название"
        :placeholder="tags ? 'Название тега' : 'Название категории'"
      /><button :disabled="pending">
        {{ editing ? "Сохранить" : "Добавить" }}</button
      ><button v-if="editing" type="button" class="ghost" @click="reset">
        Отмена
      </button>
    </form>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-else-if="pending">Загрузка…</p>
    <p v-else-if="!rows.length">Здесь пока пусто</p>
    <div v-for="item in rows" :key="item.id" class="row line">
      <RouterLink
        class="grow"
        :to="{
          path: '/documents',
          query: tags ? { tags: item.name } : { categoryId: item.id },
        }"
        >{{ item.name }}</RouterLink><button
        class="ghost"
        @click="
          editing = item.id;
          name = item.name;
        "
      >
        Переименовать</button
      ><button class="danger" @click="run('delete', item.id)">Удалить</button>
    </div>
  </section>
</template>
