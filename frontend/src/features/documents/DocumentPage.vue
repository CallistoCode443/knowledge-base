<script setup lang="ts">
import { ref } from "vue";
import { useRouter } from "vue-router";
import { date, type Doc } from "../../shared/types";
import { api, message } from "../../shared/api/client";
import ArticleBody from "../../shared/markdown/ArticleBody.vue";
import { useDocument } from "./useDocument";
const { doc, owner, path, error } = useDocument(),
  router = useRouter(),
  busy = ref(false);
async function change(remove = false) {
  if (!doc.value || busy.value) return;
  if (
    remove &&
    !confirm("Удалить документ и все его версии? Это действие нельзя отменить.")
  )
    return;
  const visibility = doc.value.visibility === "PUBLIC" ? "PRIVATE" : "PUBLIC";
  if (
    !remove &&
    visibility === "PUBLIC" &&
    !confirm(
      "Опубликовать документ для всех пользователей? Последующие изменения тоже будут видны сразу.",
    )
  )
    return;
  busy.value = true;
  error.value = "";
  const revision = doc.value.revision;
  try {
    if (remove) {
      await api(path + "?revision=" + revision, "delete");
      await router.replace("/documents");
    } else
      doc.value = await api<Doc>(path + "/visibility", "patch", {
        visibility,
        revision,
      });
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <p v-if="error" role="alert">{{ error }}</p>
  <div v-if="doc" class="stack">
    <div class="row">
      <RouterLink class="grow" :to="owner ? '/documents' : '/explore'"
        >← К библиотеке</RouterLink
      >
      <template v-if="owner"
        ><RouterLink class="btn secondary" :to="path + '/versions'"
          >История</RouterLink
        ><button class="secondary" :disabled="busy" @click="change()">
          {{
            doc.visibility === "PUBLIC" ? "Снять с публикации" : "Опубликовать"
          }}</button
        ><RouterLink class="btn" :to="path + '/edit'">Редактировать</RouterLink
        ><button class="danger" :disabled="busy" @click="change(true)">
          Удалить
        </button></template
      >
    </div>
    <section class="panel paper">
      <div class="row meta">
        <span>@{{ doc.owner.username }}</span
        ><span>{{ date(doc.updatedAt) }}</span
        ><span>{{
          doc.visibility === "PUBLIC" ? "Опубликован" : "Личный"
        }}</span
        ><span v-if="doc.category">{{ doc.category.name }}</span>
      </div>
      <h1>{{ doc.title }}</h1>
      <div class="row">
        <span v-for="tag in doc.tags" :key="tag" class="chip">{{ tag }}</span>
      </div>
      <hr />
      <ArticleBody :html="doc.html" />
    </section>
  </div>
  <p v-else-if="!error">Загрузка…</p>
</template>
