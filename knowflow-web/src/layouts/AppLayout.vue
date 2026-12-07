<script setup lang="ts">
import { onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import { storeToRefs } from 'pinia'
import AppSidebar from './AppSidebar.vue'
import AppHeader from './AppHeader.vue'
import { useAppStore } from '@/stores/app'
import { useAuthStore } from '@/stores/auth'

const route = useRoute()
const appStore = useAppStore()
const authStore = useAuthStore()
const { sidebarCollapsed, mobileSidebarOpen } = storeToRefs(appStore)

onMounted(() => {
  void appStore.loadCounts()
})

watch(
  () => [authStore.currentTenantId, authStore.roleCode, route.name],
  () => {
    void appStore.loadCounts()
  },
)
</script>

<template>
  <div
    class="app-shell"
    :class="{
      'is-collapsed': sidebarCollapsed,
      'mobile-open': mobileSidebarOpen,
    }"
  >
    <div class="mobile-backdrop" @click="appStore.setMobileSidebar(false)" />
    <AppSidebar />
    <div class="app-main">
      <AppHeader />
      <main class="app-content">
        <router-view v-slot="{ Component }">
          <transition name="page" mode="out-in">
            <component
              :is="Component"
              :key="`${route.fullPath}-${authStore.currentTenantId}-${authStore.roleCode}`"
            />
          </transition>
        </router-view>
      </main>
    </div>
  </div>
</template>
