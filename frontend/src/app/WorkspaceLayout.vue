<script setup lang="ts">
import { ref, onMounted } from "vue";
import Button from "primevue/button";
import { isReady } from "./readiness";
const pending = ref(false);
const ready = ref(false);
async function check() {
  pending.value = true;
  ready.value = await isReady();
  pending.value = false;
}
onMounted(check);
</script>
<template>
  <div class="layout-wrapper layout-static">
    <header class="layout-topbar">
      <div class="brand">
        <svg viewBox="0 0 36 36" width="36" height="36" aria-hidden="true">
          <rect width="36" height="36" rx="10" fill="#087861" />
          <path
            d="M8 9v17m5-17v17m5-17v17m4-16 6 15"
            stroke="white"
            stroke-width="2.5"
          />
        </svg>
        Knowledge Base
      </div>
      <div
        class="connection"
        role="status"
        :class="{ ready: ready && !pending }"
      >
        {{
          pending ? "Проверка…" : ready ? "Сервис доступен" : "Нет подключения"
        }}
      </div>
    </header>
    <div class="workspace">
      <aside class="layout-sidebar">
        <nav aria-label="Библиотека">
          <RouterLink to="/">
            <svg
              width="20"
              height="20"
              viewBox="0 0 24 24"
              fill="none"
              stroke="currentColor"
              stroke-width="1.7"
              aria-hidden="true"
            >
              <path d="M4 3h10l6 6v12H4Z M14 3v6h6M8 13h8m-8 4h6" />
            </svg>
            Документы
          </RouterLink>
        </nav>
      </aside>
      <main>
        <h1>Моя библиотека</h1>
        <section class="empty">
          <svg
            width="210"
            height="142"
            viewBox="0 0 210 142"
            aria-hidden="true"
          >
            <ellipse cx="104" cy="127" rx="88" ry="7" fill="#e2ece9" />
            <g stroke="#205449" stroke-width="2" stroke-linejoin="round">
              <rect
                x="45"
                y="46"
                width="31"
                height="79"
                rx="4"
                fill="#9adac4"
              />
              <rect
                x="76"
                y="23"
                width="36"
                height="102"
                rx="4"
                fill="#087861"
              />
              <path d="M45 58h31m-31 6h31m-31 49h31" />
              <path d="M84 35h20m-20 6h20m-20 70h20" stroke="#fff" />
              <g transform="rotate(-19 150 122)">
                <rect
                  x="141"
                  y="38"
                  width="29"
                  height="87"
                  rx="4"
                  fill="#ffdb92"
                />
                <path d="M141 51h29m-29 60h29" />
              </g>
            </g>
            <path
              d="M152 19v18m-9-9h18M29 76v12m-6-6h12"
              stroke="#28a083"
              stroke-width="3"
              stroke-linecap="round"
            />
          </svg>
          <h2>Здесь будут ваши документы</h2>
          <p>Личная библиотека для заметок и статей в Markdown.</p>
          <Button
            v-if="!ready"
            label="Проверить подключение"
            :loading="pending"
            outlined
            @click="check"
          />
        </section>
      </main>
    </div>
  </div>
</template>
