<script setup lang="ts">
import { ref, watch } from "vue";
import { useRouter } from "vue-router";
import { api, message } from "../../shared/api/client";
import { date, type Page } from "../../shared/types";
import { useDocument } from "./useDocument";
type Version = {
  title: string;
  versionNumber: number;
  content: string;
  createdAt: string;
};
const { owner, path, doc, error } = useDocument(),
  router = useRouter(),
  versions = ref<Page<Version>>(),
  selected = ref<Version>(),
  busy = ref(false);
const url = path + "/versions";
async function load(page = 0) {
  busy.value = true;
  try {
    selected.value = undefined;
    versions.value = await api(url + "?page=" + page);
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
watch(owner, (mine) => {
  if (mine) void load();
});
async function choose(number: number) {
  busy.value = true;
  try {
    selected.value = await api(url + "/" + number);
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
async function restore() {
  if (
    !doc.value ||
    !selected.value ||
    !confirm(
      doc.value.visibility === "PUBLIC"
        ? "Восстановить версию? Заголовок и текст сразу станут видны всем пользователям."
        : "Восстановить заголовок и текст новой версией?",
    )
  )
    return;
  busy.value = true;
  try {
    await api(url + "/" + selected.value.versionNumber + "/restore", "post", {
      revision: doc.value.revision,
    });
    await router.push(path);
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <RouterLink :to="path">← К документу</RouterLink>
  <h1>История версий</h1>
  <p v-if="error" role="alert">{{ error }}</p>
  <p v-if="doc && !owner">История доступна только владельцу.</p>
  <div v-if="versions" class="panel stack">
    <div v-if="selected">
      <h2>{{ selected.title }} · № {{ selected.versionNumber }}</h2>
      <pre>{{ selected.content }}</pre>
      <button :disabled="busy" @click="restore">Восстановить</button>
    </div>
    <button
      v-for="v in versions.items"
      :key="v.versionNumber"
      class="secondary row"
      :disabled="busy"
      @click="choose(v.versionNumber)"
    >
      № {{ v.versionNumber }} · {{ v.title }} · {{ date(v.createdAt) }}
    </button>
    <div v-if="versions.page || versions.hasNext" class="row">
      <button
        :disabled="busy || !versions.page"
        @click="load(versions.page - 1)"
      >
        Назад</button
      ><button
        :disabled="busy || !versions.hasNext"
        @click="load(versions.page + 1)"
      >
        Далее
      </button>
    </div>
  </div>
  <p v-if="busy">Загрузка…</p>
</template>
