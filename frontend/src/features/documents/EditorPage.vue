<script setup lang="ts">
import { ref, watch, onMounted } from "vue";
import { useRouter } from "vue-router";
import axios from "axios";

import { useDocument } from "./useDocument";
import { api, message } from "../../shared/api/client";
import { formData } from "./form";
import type { Named, Doc } from "../../shared/types";
import ArticleBody from "../../shared/markdown/ArticleBody.vue";
const { doc, owner, id, path, error } = useDocument(),
  router = useRouter();
const title = ref(""),
  content = ref(""),
  tags = ref<string[]>([]),
  category = ref<number | null>(null),
  categories = ref<Named[]>([]),
  available = ref<string[]>([]),
  tag = ref("");
function addTag() {
  const value = tag.value.trim().toLowerCase();
  if (value && !tags.value.includes(value)) tags.value.push(value);
  tag.value = "";
}
const busy = ref(false),
  preview = ref(false),
  html = ref(""),
  conflict = ref(false);
watch(doc, (value) => {
  if (value && owner.value) {
    title.value = value.title;
    content.value = value.content;
    tags.value = [...value.tags];
    category.value = value.category?.id ?? null;
  }
});
onMounted(async () => {
  try {
    categories.value = await api<Named[]>("/categories");
    available.value = (await api<Named[]>("/tags")).map((t) => t.name);
  } catch (e) {
    error.value = message(e);
  }
});
async function run(show = false) {
  if (busy.value) return;
  busy.value = true;
  error.value = "";
  try {
    if (show) {
      html.value = (
        await api<{ html: string }>("/documents/preview", "post", {
          content: content.value,
        })
      ).html;
      preview.value = true;
      return;
    }
    addTag();
    const input = formData(
      title.value,
      content.value,
      category.value,
      tags.value,
      doc.value?.revision,
    );
    const saved = await api<Doc>(
      id ? path : "/documents",
      id ? "put" : "post",
      input,
    );
    await router.replace("/documents/" + saved.id);
  } catch (e) {
    error.value = message(e);
    conflict.value = axios.isAxiosError(e) && e.response?.status === 409;
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <h1>{{ id ? "Редактирование" : "Новый документ" }}</h1>
  <p v-if="error" role="alert">
    {{ error }}
    <a v-if="conflict" :href="path" target="_blank" rel="noopener"
      >Открыть актуальную версию отдельно</a
    >
  </p>
  <p v-if="id && doc && !owner" role="alert">
    Изменять документ может только владелец.
  </p>
  <form v-else-if="!id || owner" class="stack panel" @submit.prevent="run()">
    <p v-if="doc?.visibility === 'PUBLIC'" class="warning">
      Изменения будут опубликованы сразу после сохранения.
    </p>
    <label
      >Название<input
        v-model="title"
        maxlength="255"
        :required="!!id"
        placeholder="Из заголовка Markdown или «Без названия»"
    /></label>
    <div class="grid document-fields">
      <label
        >Категория<select v-model="category">
          <option :value="null">Без категории</option>
          <option v-for="c in categories" :key="c.id" :value="c.id">
            {{ c.name }}
          </option>
        </select></label
      >
      <label
        >Теги<input
          v-model="tag"
          list="availableTags"
          placeholder="Введите тег и нажмите Enter"
          @keydown.enter.prevent="addTag"
        />
        <datalist id="availableTags">
          <option v-for="name in available" :key="name" :value="name" />
        </datalist>
        <div v-if="tags.length" class="row">
          <button
            v-for="name in tags"
            :key="name"
            class="chip"
            type="button"
            @click="tags = tags.filter((t) => t !== name)"
          >
            {{ name }} ×
          </button>
        </div></label
      >
    </div>
    <div class="row">
      <button
        type="button"
        :class="{ secondary: preview }"
        @click="preview = false"
      >
        Markdown</button
      ><button
        type="button"
        :disabled="busy"
        :class="{ secondary: !preview }"
        @click="run(true)"
      >
        Предпросмотр
      </button>
    </div>
    <ArticleBody v-if="preview" :html="html" /><textarea
      v-else
      v-model="content"
      aria-label="Markdown"
      placeholder="Начните писать в Markdown…"
      rows="15"
    />
    <div class="row">
      <button :disabled="busy">Сохранить</button
      ><RouterLink class="btn secondary" :to="id ? path : '/documents'"
        >Отмена</RouterLink
      >
    </div>
  </form>
  <p v-else-if="!error">Загрузка…</p>
</template>

<style scoped>
.document-fields {
  align-items: start;
}
.document-fields select,
.document-fields input {
  height: 3rem;
}
</style>
