<script setup>
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useToastStore } from '@/stores/useToastStore'
import AccountLayout from './user/AccountLayout.vue'

const route = useRoute()
const router = useRouter()
const toast = useToastStore()
const confirmed = ref(false)
const installment = ref(0)
function completeDemo() {
  if (!confirmed.value) return
  toast.success('결제 시연을 마쳤어요. 실제로 청구된 금액은 없습니다.')
  router.push('/main')
}
</script>

<template>
  <AccountLayout>
    <h1 class="account-title">결제 체험</h1>
    <p class="account-switch">
      가상 결제 수단으로 과정을 확인해 보세요. 실제 결제나 멤버십 변경은 이뤄지지 않아요.
    </p>
    <form @submit.prevent="completeDemo">
      <dl>
        <div>
          <dt>멤버십</dt>
          <dd>{{ route.query.plan || 'Standard' }}</dd>
        </div>
        <div>
          <dt>결제 주기</dt>
          <dd>{{ route.query.period || '월간' }}</dd>
        </div>
        <div>
          <dt>시연 금액</dt>
          <dd>&#36;{{ route.query.price || '0.00' }}</dd>
        </div>
        <div>
          <dt>결제 수단</dt>
          <dd>데모 카드</dd>
        </div>
        <div>
          <dt><label for="installment">할부 설정</label></dt>
          <dd>
            <select id="installment" v-model="installment">
              <option :value="0">일시불</option>
              <option v-for="n in [2, 3, 6]" :key="n" :value="n">{{ n }}개월</option>
            </select>
          </dd>
        </div>
      </dl>
      <label class="agreement"
        ><input v-model="confirmed" type="checkbox" /> 시연용 결제임을 확인했어요.</label
      >
      <button type="submit" :disabled="!confirmed" class="account-submit">결제 체험 완료</button>
    </form>
  </AccountLayout>
</template>
<style scoped>
dl {
  display: grid;
  gap: 16px;
}
dl > div {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}
dt {
  color: var(--text-muted);
}
dd {
  font-weight: 650;
  text-align: right;
  overflow-wrap: anywhere;
}
select {
  padding: 8px 16px;
  border-radius: 10px;
  border: 1px solid var(--border-strong);
  background: var(--bg-main);
}
.agreement {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 22px 0;
  margin-top: 16px;
  border-top: 1px solid var(--border-color);
  cursor: pointer;
}
input {
  width: 19px;
  height: 19px;
}
</style>
