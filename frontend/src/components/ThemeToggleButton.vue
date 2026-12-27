<script setup lang="ts">
import { useTheme } from '@/composables/useTheme';

const { theme, toggleLabel, toggleTheme } = useTheme();
</script>

<template>
  <button
    type="button"
    class="icon-btn theme-btn"
    :aria-label="toggleLabel"
    :title="toggleLabel"
    :data-theme-state="theme"
    data-testid="theme-toggle"
    @click="toggleTheme"
  >
    <svg
      v-if="theme === 'dark'"
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.9"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
    >
      <circle cx="12" cy="12" r="4"></circle>
      <path d="M12 2.5v2"></path>
      <path d="M12 19.5v2"></path>
      <path d="M4.6 4.6l1.4 1.4"></path>
      <path d="M18 18l1.4 1.4"></path>
      <path d="M2.5 12h2"></path>
      <path d="M19.5 12h2"></path>
      <path d="M4.6 19.4l1.4-1.4"></path>
      <path d="M18 6l1.4-1.4"></path>
    </svg>
    <svg
      v-else
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.9"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
    >
      <path d="M20.5 14.2A8.5 8.5 0 0 1 9.8 3.5 8.5 8.5 0 1 0 20.5 14.2z"></path>
    </svg>
  </button>
</template>
