<script setup>
/**
 * 侧栏导航：AI Wear 字标 + 四个 RouterLink（图片编辑、图片合并、我的图片、历史记录），
 * 通过 route.path 高亮当前项。图标为内联线性 SVG（currentColor），随文字颜色变化。
 */
import { RouterLink, useRoute } from 'vue-router'

const route = useRoute()
</script>

<template>
  <aside class="sider">
    <div class="sider-logo">
      <span class="wordmark">AI&nbsp;Wear</span>
    </div>

    <div class="sider-divider" aria-hidden="true" />

    <nav class="menu">
      <RouterLink to="/edit" class="menu-item" :class="{ active: route.path === '/edit' }">
        <span class="mi-ico">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <path d="M12 20h9" />
            <path d="M16.5 3.5a2.12 2.12 0 0 1 3 3L7 19l-4 1 1-4Z" />
          </svg>
        </span>
        <span>图片编辑</span>
      </RouterLink>
      <RouterLink to="/merge" class="menu-item" :class="{ active: route.path === '/merge' }">
        <span class="mi-ico">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <rect x="3" y="3" width="12" height="12" rx="2" />
            <path d="M9 9h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H9" />
          </svg>
        </span>
        <span>图片合并</span>
      </RouterLink>
      <RouterLink to="/images" class="menu-item" :class="{ active: route.path === '/images' }">
        <span class="mi-ico">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <rect x="3" y="5" width="18" height="14" rx="2" />
            <circle cx="8.5" cy="10" r="1.5" />
            <path d="m21 15.5-4.5-4.5L9 18.5" />
          </svg>
        </span>
        <span>我的图片</span>
      </RouterLink>
      <RouterLink to="/records" class="menu-item" :class="{ active: route.path === '/records' }">
        <span class="mi-ico">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <circle cx="12" cy="12" r="9" />
            <path d="M12 7v5l3 2" />
          </svg>
        </span>
        <span>历史记录</span>
      </RouterLink>
    </nav>
  </aside>
</template>

<style scoped>
.sider {
  position: sticky;
  top: 0;
  width: 152px;
  height: 100vh;
  padding: 20px 12px 16px;
  background: var(--surface);
  border-right: 1px solid var(--border);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.sider-logo {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 4px 0 12px;
}

.sider-divider {
  height: 1px;
  background: var(--border);
  margin: 0 6px 10px;
}

.menu {
  display: flex;
  flex-direction: column;
  gap: 2px;
}
.menu-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border-radius: 8px;
  color: var(--text-2);
  border: none;
  transition: background 0.16s ease, color 0.16s ease;
  text-decoration: none;
  font-size: 13.5px;
  font-weight: 500;
}
.menu-item:hover {
  background: #F5F3EF;
  color: var(--text);
}
.menu-item.active {
  background: var(--primary-soft);
  color: var(--text);
  font-weight: 600;
}
.mi-ico {
  width: 22px;
  height: 22px;
  flex-shrink: 0;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: inherit;
}
.menu-item .mi-ico svg {
  width: 17px;
  height: 17px;
  display: block;
}

@media (max-width: 980px) {
  .sider {
    position: relative;
    height: auto;
  }
}
</style>
