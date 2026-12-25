<script setup lang="ts">
import type { Segment } from "../../shared/types";
defineProps<{ parts: Segment[] }>();
</script>
<template>
  <template v-for="(part, i) in parts" :key="i"
    ><mark v-if="part.matched">{{ part.text }}</mark
    ><template v-else>{{ part.text }}</template></template
  >
</template>
