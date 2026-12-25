<script setup lang="ts">
import DownloadCard from './DownloadCard.vue'

/** Download cards for Windows and Android: side by side on wide screens, stacked on narrow ones. */
</script>

<template>
  <div class="dl-row vp-raw">
    <DownloadCard />
    <DownloadCard android />
  </div>
</template>

<style scoped>
.dl-row {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
  margin: 20px 0 8px;
}

@media (max-width: 640px) {
  .dl-row {
    grid-template-columns: minmax(0, 1fr);
  }
}
</style>
