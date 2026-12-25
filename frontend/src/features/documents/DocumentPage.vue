<script setup lang="ts">
import Button from "primevue/button";
import Dialog from "primevue/dialog";
import { ref } from "vue";
import { useRouter } from "vue-router";
import { date, type Doc } from "../../shared/types";
import { api, message } from "../../shared/api/client";
import ArticleBody from "../../shared/markdown/ArticleBody.vue";
import { useDocument } from "./useDocument";
const { doc, owner, path, error } = useDocument(),
  router = useRouter(),
  busy = ref(false);
const publishing = ref(false);
function toggleVisibility() {
  if (doc.value?.visibility === "PRIVATE") {
    error.value = "";
    publishing.value = true;
  } else {
    void change();
  }
}
async function change(remove = false) {
  if (!doc.value || busy.value) return;
  if (
    remove &&
    !confirm("Удалить документ и все его версии? Это действие нельзя отменить.")
  )
    return;
  const visibility = doc.value.visibility === "PUBLIC" ? "PRIVATE" : "PUBLIC";
  busy.value = true;
  error.value = "";
  const revision = doc.value.revision;
  try {
    if (remove) {
      await api(path + "?revision=" + revision, "delete");
      await router.replace("/documents");
    } else {
      doc.value = await api<Doc>(path + "/visibility", "patch", {
        visibility,
        revision,
      });
      publishing.value = false;
    }
  } catch (e) {
    error.value = message(e);
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <p v-if="error && !publishing" role="alert">{{ error }}</p>
  <div v-if="doc" class="stack">
    <div class="row">
      <RouterLink class="grow" :to="owner ? '/documents' : '/explore'"
        >← К библиотеке</RouterLink
      >
      <template v-if="owner"
        ><RouterLink class="btn secondary" :to="path + '/versions'"
          >История</RouterLink
        ><button class="secondary" :disabled="busy" @click="toggleVisibility">
          {{
            doc.visibility === "PUBLIC" ? "Снять с публикации" : "Опубликовать"
          }}</button
        ><RouterLink class="btn" :to="path + '/edit'">Редактировать</RouterLink
        ><button class="danger" :disabled="busy" @click="change(true)">
          Удалить
        </button></template
      >
    </div>
    <Dialog
      v-if="owner"
      v-model:visible="publishing"
      modal
      header="Опубликовать документ?"
      :draggable="false"
      :closable="!busy"
      :close-on-escape="!busy"
      :close-button-props="{ 'aria-label': 'Закрыть' }"
      :style="{ width: '30rem', maxWidth: 'calc(100vw - 2rem)' }"
      aria-describedby="publish-description"
      @hide="error = ''"
    >
      <div class="publication">
        <svg
          width="24"
          height="24"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.7"
          aria-hidden="true"
        >
          <circle cx="12" cy="12" r="10" />
          <ellipse cx="12" cy="12" rx="4.5" ry="10" />
          <path d="M2 12h20" />
        </svg>
        <div>
          <small>Общая библиотека</small><strong>{{ doc.title }}</strong>
        </div>
      </div>
      <p id="publish-description">
        Все пользователи смогут найти и прочитать документ. После сохранения
        правок они сразу увидят изменения.
      </p>
      <p v-if="error" role="alert">{{ error }}</p>
      <template #footer>
        <Button
          label="Отмена"
          severity="secondary"
          outlined
          autofocus
          :disabled="busy"
          @click="publishing = false"
        />
        <Button
          label="Опубликовать"
          class="publish-button"
          :loading="busy"
          @click="change()"
        />
      </template>
    </Dialog>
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

<style scoped>
.publication {
  display: flex;
  align-items: center;
  gap: 14px;
  background: #e9f7f1;
  border-radius: 12px;
  padding: 14px 16px;
  margin-bottom: 16px;
  color: #164e43;
}
.publication svg {
  flex: none;
  color: var(--green);
}
.publication strong {
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.publish-button {
  background: var(--green);
  border-color: var(--green);
}
</style>
