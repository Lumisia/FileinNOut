<script setup>
/**
 * 빈 화면 공통 컴포넌트 — 아이콘 + 제목 + 설명 + 액션(기본 슬롯).
 * 화면별 원인과 다음 행동(CTA)을 한 곳에서 일관되게 표현한다. 토큰 사용(다크 대응).
 */
defineProps({
  icon: { type: String, default: 'fa-regular fa-folder-open' },
  flat: Boolean,
  title: { type: String, default: '' },
  description: { type: String, default: '' },
})
</script>

<template>
  <div class="empty-state" :class="{ 'first-upload': icon.includes('cloud-arrow-up'), flat }" role="status">
    <div v-if="icon.includes('cloud-arrow-up')" class="empty-art" aria-hidden="true">
      <img src="@/assets/sky/folder.png" alt=""/>
    </div>
    <span v-else class="empty-state__icon" aria-hidden="true">
      <i :class="icon"></i>
    </span>
    <p v-if="title" class="empty-state__title">{{ title }}</p>
    <p v-if="description" class="empty-state__desc">{{ description }}</p>
    <div v-if="$slots.default" class="empty-state__actions">
      <slot></slot>
    </div>
  </div>
</template>

<style scoped>
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 0.55rem;
  padding: 3rem 1.5rem;
  text-align: center;
  min-height: min(48svh, 500px);
  justify-content:center;
  word-break:keep-all;
}

.empty-state:not(.first-upload, .flat) {
  border-radius:16px;
  background: color-mix(in srgb, var(--bg-elevated, var(--bg-main)) 70%, transparent);
}

.empty-state__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 3.4rem;
  height: 3.4rem;
  margin-bottom: 0.2rem;
  border-radius: 999px;
  font-size: 1.5rem;
  color: var(--accent, #2563eb);
  background: color-mix(in srgb, var(--accent, #2563eb) 12%, transparent);
}

.empty-state__title {
  font-size: 22px;
  letter-spacing:-.03em;
  font-weight: 800;
  color: var(--text-main);
}

.empty-state__desc {
  max-width: 30rem;
  font-size: 15px;
  line-height: 1.6;
  color: var(--text-muted);
}

.empty-state__actions {
  margin-top: 0.6rem;
  display: flex;
  flex-wrap: wrap;
  gap: 0.55rem;
  justify-content: center;
}
.empty-art {position:relative;margin-bottom:10px}
.empty-art img {width:122px;filter:drop-shadow(0 12px 12px #2877bf25)}
.empty-state__title {font-weight:730}
@media(max-width:600px){
 .empty-state {min-height:320px;padding:28px 18px}
 .empty-art img {width:94px}
 .empty-state__desc {max-width:250px;line-height:1.55}
 .empty-state__title {font-size:20px}
}
</style>
