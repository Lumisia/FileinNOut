<script setup>
import { useRouter } from 'vue-router'
import AccountLayout from './user/AccountLayout.vue'
const router = useRouter()
</script>

<template>
  <AccountLayout>
    <h1 class="account-title">페이지를 찾을 수 없어요</h1>
    <p class="account-switch">
      주소가 바뀌었거나 삭제된 페이지예요. 입력한 주소를 다시 확인해 주세요. (404)
    </p>
    <RouterLink class="account-submit" :to="{ name: 'home' }">홈으로 가기</RouterLink>
    <nav aria-label="다른 페이지">
      <button type="button" @click="router.back()">이전 페이지</button>
      <RouterLink :to="{ name: 'drive' }">드라이브</RouterLink>
      <RouterLink :to="{ name: 'shareFile' }">공유 파일</RouterLink>
      <RouterLink :to="{ name: 'trash' }">휴지통</RouterLink>
    </nav>
  </AccountLayout>
</template>
<style scoped>
nav {
  display: flex;
  gap: 16px;
  justify-content: center;
  flex-wrap: wrap;
  margin-top: 24px;
  color: var(--accent);
  font-size: 15px;
  font-weight: 600;
}
</style>
