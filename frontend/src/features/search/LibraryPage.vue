<script setup lang="ts">
import { ref, reactive, watch, onMounted, computed } from "vue";
import { useRoute, useRouter } from "vue-router";
import MultiSelect from "primevue/multiselect";
import { api, message } from "../../shared/api/client";
import {
  date,
  type Hit,
  type Summary,
  type Named,
  type Page,
  type Doc,
} from "../../shared/types";
import HighlightText from "./HighlightText.vue";
import BookArt from "../../app/BookArt.vue";
const route = useRoute(),
  router = useRouter(),
  shared = route.path === "/explore";
const q = ref(""),
  filters = ref(!!route.query.tags || !!route.query.categoryId);
const f = reactive({
  tags: route.query.tags ? [String(route.query.tags)] : ([] as string[]),
  visibility: "",
  categoryId: String(route.query.categoryId || ""),
  sort: "",
  createdFrom: "",
  createdTo: "",
  updatedFrom: "",
  updatedTo: "",
});
const tags = ref<Named[]>([]),
  categories = ref<Named[]>([]),
  rows = ref<Hit[]>([]),
  page = ref(0),
  next = ref(false);
const busy = ref(true),
  error = ref(""),
  upload = ref(false),
  uploadError = ref("");
const active = computed(
  () => !!q.value.trim() || Object.values(f).some((v) => v.length),
);
const dates = {
  createdFrom: "Создан с",
  createdTo: "Создан по",
  updatedFrom: "Изменён с",
  updatedTo: "Изменён по",
};
function reset() {
  q.value = "";
  Object.assign(f, {
    tags: [],
    visibility: "",
    categoryId: "",
    sort: "",
    createdFrom: "",
    createdTo: "",
    updatedFrom: "",
    updatedTo: "",
  });
}
watch(
  [q, f],
  () => {
    page.value = 0;
  },
  { flush: "sync" },
);
watch(
  [q, f, page],
  (_, __, cleanup) => {
    const ctrl = new AbortController();
    busy.value = true;
    error.value = "";
    const timer = setTimeout(
      async () => {
        const query = q.value.trim();
        const params = new URLSearchParams({
          scope: shared ? "PUBLIC" : "MY",
          page: String(page.value),
          size: "20",
        });
        if (query) params.set("q", query);
        for (const tag of f.tags) params.append("tags", tag);
        for (const k of ["visibility", "categoryId", "sort"] as const)
          if (f[k]) params.set(k, f[k]);
        try {
          for (const key of Object.keys(dates) as (keyof typeof dates)[])
            if (f[key]) {
              const day = new Date(f[key] + "T00:00:00");
              if (key.endsWith("To")) day.setDate(day.getDate() + 1);
              params.set(key, day.toISOString());
            }
          const result = await api<Page<Hit | Summary>>(
            query ? "/search" : "/documents",
            "get",
            undefined,
            { params, signal: ctrl.signal },
          );
          if (ctrl.signal.aborted) return;
          rows.value = result.items.map((item) =>
            "document" in item
              ? item
              : {
                  document: item,
                  titleHighlight: [{ text: item.title, matched: false }],
                  fragments: [],
                },
          );
          next.value = result.hasNext;
        } catch (e) {
          if (!ctrl.signal.aborted) error.value = message(e);
        } finally {
          if (!ctrl.signal.aborted) busy.value = false;
        }
      },
      q.value ? 280 : 0,
    );
    cleanup(() => {
      clearTimeout(timer);
      ctrl.abort();
    });
  },
  { immediate: true },
);
onMounted(async () => {
  try {
    tags.value = await api<Named[]>("/tags");
    if (!shared) categories.value = await api<Named[]>("/categories");
  } catch (e) {
    uploadError.value = message(e);
  }
});
async function importFile(e: Event) {
  const input = e.target as HTMLInputElement,
    file = input.files?.[0];
  if (!file) return;
  uploadError.value = "";
  upload.value = true;
  try {
    const data = new FormData();
    data.append("file", file);
    const doc = await api<Doc>("/documents/import", "post", data);
    await router.push("/documents/" + doc.id);
  } catch (e) {
    uploadError.value = message(e);
  } finally {
    upload.value = false;
    input.value = "";
  }
}
function addTag(tag: string) {
  if (!tags.value.some((v) => v.name === tag))
    tags.value.push({ id: -tags.value.length - 1, name: tag });
  if (!f.tags.includes(tag)) f.tags.push(tag);
  filters.value = true;
}
const custom = ref("");
const terms = computed(() =>
  q.value.toLowerCase().split(/\s+/).filter(Boolean),
);
function matchesTag(tag: string) {
  return terms.value.some((term) => tag.toLowerCase().includes(term));
}
</script>
<template>
  <div class="row title">
    <h1 class="grow">{{ shared ? "Общая библиотека" : "Моя библиотека" }}</h1>
    <template v-if="!shared"
      ><label class="secondary btn"
        >{{ upload ? "Загрузка…" : "Импорт .md"
        }}<input
          type="file"
          accept=".md"
          :disabled="upload"
          @change="importFile" /></label
      ><RouterLink class="btn" to="/documents/new"
        >＋ Создать документ</RouterLink
      ></template
    >
  </div>
  <p v-if="uploadError" role="alert">{{ uploadError }}</p>
  <section class="panel stack">
    <div class="row">
      <div class="search grow">
        <svg
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="2"
        >
          <circle cx="10" cy="10" r="7" />
          <path d="m15 15 6 6" /></svg
        ><input
          v-model="q"
          type="search"
          aria-label="Поиск"
          placeholder="Поиск по документам"
        />
      </div>
      <button
        class="secondary"
        :aria-expanded="filters"
        @click="filters = !filters"
      >
        Фильтры {{ filters ? "−" : "+" }}</button
      ><button v-if="active" class="ghost" @click="reset">Сбросить</button>
    </div>
    <div v-if="filters" class="grid">
      <label
        >Сортировка<select v-model="f.sort">
          <option value="">
            {{ q.trim() ? "По релевантности" : "Сначала изменённые" }}
          </option>
          <option value="CREATED_DESC">Сначала новые</option>
          <option value="CREATED_ASC">Сначала старые</option>
          <option value="UPDATED_DESC">Недавно изменённые</option>
          <option value="UPDATED_ASC">Давно изменённые</option>
        </select></label
      >
      <template v-if="!shared"
        ><label
          >Категория<select v-model="f.categoryId">
            <option value="">Все категории</option>
            <option v-for="c in categories" :key="c.id" :value="String(c.id)">
              {{ c.name }}
            </option>
          </select></label
        >
        <label
          >Видимость<select v-model="f.visibility">
            <option value="">Все</option>
            <option value="PRIVATE">Личные</option>
            <option value="PUBLIC">Опубликованные</option>
          </select></label
        ></template
      >
      <label
        >Теги<MultiSelect
          v-model="f.tags"
          :options="tags"
          option-label="name"
          option-value="name"
          placeholder="Все теги"
          filter
          empty-message="Нет тегов"
      /></label>
      <form
        v-if="shared"
        class="row"
        @submit.prevent="
          if (custom) {
            addTag(custom);
            custom = '';
          }
        "
      >
        <input
          v-model.trim="custom"
          class="grow"
          placeholder="Другой тег"
        /><button>＋</button>
      </form>
      <label v-for="(text, key) in dates" :key="key"
        >{{ text }}<input v-model="f[key]" type="date"
      /></label>
    </div>
  </section>
  <p v-if="busy" role="status">Загрузка…</p>
  <p v-else-if="error" role="alert">{{ error }}</p>
  <template v-else>
    <div v-if="!rows.length" class="empty">
      <BookArt />
      <h2>
        {{
          active
            ? "Ничего не найдено"
            : shared
              ? "Пока нет публикаций"
              : "Здесь будут ваши документы"
        }}
      </h2>
      <p>
        {{
          page || next
            ? "Индекс обновляется. Попробуйте другую страницу."
            : active
              ? "Измените запрос или фильтры."
              : shared
                ? "Здесь появятся статьи участников."
                : "Создайте первую заметку или загрузите Markdown-файл."
        }}
      </p>
    </div>
    <article v-for="hit in rows" :key="hit.document.id" class="panel result">
      <div class="row meta">
        <span v-if="shared">@{{ hit.document.owner.username }}</span
        ><span
          v-else
          :class="{ published: hit.document.visibility === 'PUBLIC' }"
          >{{
            hit.document.visibility === "PUBLIC" ? "Опубликован" : "Личный"
          }}</span
        ><span v-if="hit.document.category">{{
          hit.document.category.name
        }}</span
        ><time>{{ date(hit.document.updatedAt) }}</time>
      </div>
      <h2>
        <RouterLink :to="'/documents/' + hit.document.id"
          ><HighlightText :parts="hit.titleHighlight"
        /></RouterLink>
      </h2>
      <p v-for="(parts, i) in hit.fragments" :key="i">
        <HighlightText :parts="parts" />
      </p>
      <div class="row">
        <button
          v-for="tag in hit.document.tags"
          :key="tag"
          class="chip"
          @click="addTag(tag)"
        >
          <mark v-if="matchesTag(tag)">{{ tag }}</mark><template v-else>{{
            tag
          }}</template>
        </button>
      </div>
    </article>
    <div v-if="page || next" class="row pages">
      <button :disabled="!page" @click="page--">Назад</button>Страница
      {{ page + 1 }}<button :disabled="!next" @click="page++">Далее</button>
    </div></template
  >
</template>

<style scoped>
.grid select,
.grid input,
.grid .p-multiselect,
.grid button {
  height: 3rem;
}
.grid .p-multiselect {
  align-items: center;
}
</style>
