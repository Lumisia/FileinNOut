<script setup>
import { ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api from '@/api/user'
import { useAuthStore } from '@/stores/useAuthStore'
import AccountLayout from './AccountLayout.vue'
import AccountField from './AccountField.vue'
import SocialLogin from './SocialLogin.vue'
import { useAccountForm } from './useAccountForm'

const route = useRoute()
const router = useRouter()
const authStore = useAuthStore()
const { fields, busy, touched, errorFor, validate, message } = useAccountForm()
const selected = ref('')
const submitButton = ref(null)
const accounts = [
  {
    name: '관리자',
    role: 'ADMIN',
    email: 'demo.admin@fileinnout.com',
    icon: 'M12 3 3 7v5q0 6 9 10 9-4 9-10V7ZM8 12l3 3 5-6',
  },
  {
    name: '편집자',
    role: 'WRITE',
    email: 'demo.editor@fileinnout.com',
    icon: 'm4 15 12-12a2 2 0 0 1 3 0l2 2a2 2 0 0 1 0 3L9 20l-6 1ZM14 5l5 5',
  },
  {
    name: '뷰어',
    role: 'READ',
    email: 'demo.viewer@fileinnout.com',
    icon: 'M2 12Q12 -3 22 12Q12 27 2 12ZM15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
  },
]
watch(
  () => route.query.error,
  (error) => {
    message.value =
      error === 'oauth2_account_conflict'
        ? '이 이메일은 이미 등록되어 있어요. 처음 가입한 방법으로 로그인해 주세요.'
        : error === 'oauth2'
          ? '소셜 로그인을 완료하지 못했어요. 다시 시도해 주세요.'
          : ''
  },
  { immediate: true },
)

function clearSelection() {
  selected.value = ''
  message.value = ''
}

function selectAccount(account) {
  selected.value = account.name
  fields.email = account.email
  fields.password = 'Demo1234!'
  submitButton.value?.focus()
  message.value = ''
}

async function login(event) {
  if (!validate(event.currentTarget)) return
  busy.value = true
  try {
    const res = await api.login({ email: fields.email.trim(), password: fields.password })
    const header = res.headers?.authorization || res.headers?.Authorization
    const token = header?.replace(/^Bearer\s+/i, '') || res.data?.accessToken
    if (!token) {
      message.value = '로그인하지 못했어요. 이메일과 비밀번호를 확인해 주세요.'
      return
    }
    authStore.login(token)
    await router.push({ name: 'main' })
  } catch (error) {
    message.value = [400, 401, 403].includes(error.response?.status)
      ? '이메일과 비밀번호, 가입 메일의 인증 여부를 확인해 주세요.'
      : '로그인하지 못했어요. 잠시 후 다시 시도해 주세요.'
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <AccountLayout>
    <h1 class="account-title">로그인</h1>
    <p class="account-switch">처음 방문하셨나요? <RouterLink to="/signup">회원가입</RouterLink></p>
    <form
      novalidate
      @submit.prevent="login"
      @input="clearSelection"
    >
      <fieldset :disabled="busy" class="account-fields">
        <AccountField
          id="email"
          v-model="fields.email"
          type="email"
          label="이메일"
          autocomplete="username"
          placeholder="name@example.com"
          :error="errorFor('email')"
          @blur="touched.email = true"
        />
        <AccountField
          id="password"
          v-model="fields.password"
          type="password"
          label="비밀번호"
          autocomplete="current-password"
          placeholder="비밀번호를 입력해 주세요"
          :error="errorFor('password')"
          @blur="touched.password = true"
        />
        <RouterLink class="account-help" to="/FindMember">계정 찾기</RouterLink>
        <p v-if="message" role="alert" class="account-error">{{ message }}</p>
        <button ref="submitButton" class="account-submit" type="submit">
          {{ busy ? '로그인 중…' : selected ? selected + '로 데모 로그인' : '로그인' }}
        </button>
      </fieldset>
    </form>
    <div class="account-or">간편 로그인</div>
    <SocialLogin />
    <section class="demo-options" aria-labelledby="demo-title">
      <h2 id="demo-title">데모 체험하기</h2>
      <p aria-live="polite">
        {{
          selected
            ? selected + ' 계정을 입력했어요. 위의 로그인 버튼을 눌러 주세요.'
            : '역할을 고르면 데모 계정이 자동으로 입력돼요.'
        }}
      </p>
      <div class="demo-choices">
        <button
          v-for="account in accounts"
          :key="account.role"
          type="button"
          :disabled="busy"
          :aria-pressed="selected === account.name"
          data-testid="demo-account"
          @click="selectAccount(account)"
        >
          <svg
            viewBox="0 0 24 24"
            width="18"
            height="18"
            stroke="currentColor"
            fill="none"
            stroke-width="1.8"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path :d="account.icon" />
          </svg>
          {{ account.name }}
          <span class="sr-only"
            >표시 이름 Demo {{ account.name }}, 이메일 {{ account.email }}, 전역 권한 ROLE_USER,
            워크스페이스 권한 {{ account.role }}</span
          >
        </button>
      </div>
    </section>
  </AccountLayout>
</template>
