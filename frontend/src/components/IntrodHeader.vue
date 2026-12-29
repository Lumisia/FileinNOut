<template>
  <header>
    <RouterLink class="brand" to="#top" aria-label="FileInNOut 처음으로"
      ><img src="@/assets/sky/brand.png" alt="" />FileInNOut</RouterLink
    >
    <nav aria-label="서비스 기능">
      <RouterLink to="#files">파일 관리</RouterLink><RouterLink to="#docs">공동 편집</RouterLink
      ><RouterLink to="#talk">팀 채팅</RouterLink>
    </nav>
    <slot />
  </header>
</template>
<style scoped>
nav {
  display: flex;
  align-items: center;
  gap: clamp(26px, 3vw, 54px);
  font-weight: 620;
  font-size: 17px;
  position: absolute;
  left: 50%;
  transform: translateX(-50%);
}
nav a {
  padding: 12px 0;
  transition: color 0.15s;
}
nav a:hover {
  color: var(--blue);
}
a:focus-visible {
  outline: 3px solid #004cad;
  outline-offset: 6px;
  border-radius: 8px;
}
@media (max-width: 960px) {
  nav {
    gap: 22px;
    font-size: 16px;
  }
}
@media (max-width: 760px) {
  nav {
    display: none;
  }
}
</style>
