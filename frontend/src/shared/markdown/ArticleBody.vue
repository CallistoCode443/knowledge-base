<script setup lang="ts">
// Only the server-rendered, escaped html field from DocumentView or Preview.
defineProps<{ html: string }>();
</script>
<template><article class="markdown" v-html="html"></article></template>
