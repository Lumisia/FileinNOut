<script setup>
import { nextTick, ref } from 'vue'
import api from '@/api/user'
import AccountField from './AccountField.vue'
import AccountLayout from './AccountLayout.vue'
import { useAccountForm } from './useAccountForm'

const { fields, busy, message, validate, touched, errorFor } = useAccountForm(true)
const success = ref(false)
const heading = ref(null)
const inputs = [
  { id: 'name', label: '닉네임', autocomplete: 'nickname', placeholder: '영문과 숫자 조합 2~12자' },
  {
    id: 'email',
    type: 'email',
    label: '이메일',
    autocomplete: 'email',
    placeholder: 'name@example.com',
  },
  {
    id: 'password',
    type: 'password',
    label: '비밀번호',
    autocomplete: 'new-password',
    placeholder: '8자 이상 입력해 주세요',
    hint: '영문, 숫자, 특수문자(@$!%*?&)를 모두 사용해 주세요.',
  },
  {
    id: 'confirm',
    type: 'password',
    label: '비밀번호 확인',
    autocomplete: 'new-password',
    placeholder: '비밀번호를 한 번 더 입력해 주세요',
  },
]
function showFailure(code) {
  message.value =
    Number(code) === 3003
      ? '이미 가입한 이메일이에요. 로그인하거나 다른 이메일을 입력해 주세요.'
      : '가입을 완료하지 못했어요. 잠시 후 다시 시도해 주세요.'
}
async function signup(event) {
  if (!validate(event.currentTarget)) return
  busy.value = true
  try {
    const { data } = await api.signup({
      name: fields.name.trim(),
      email: fields.email.trim(),
      password: fields.password,
    })
    if (data?.success !== true) return showFailure(data?.code)
    fields.password = fields.confirm = ''
    success.value = true
    await nextTick()
    heading.value?.focus()
  } catch (error) {
    showFailure(error.response?.data?.code)
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <AccountLayout>
    <section v-if="success" class="account-success">
      <img src="@/assets/sky/done.png" width="78" alt="" />
      <h1 ref="heading" class="account-title" tabindex="-1">이메일을 확인해 주세요</h1>
      <p>
        <strong>{{ fields.email.trim() }}</strong> 주소로 보낸 인증 링크를 열면 가입이 완료돼요.
        메일이 보이지 않으면 스팸함도 확인해 주세요.
      </p>
      <RouterLink class="account-submit" to="/login">로그인으로 이동</RouterLink>
    </section>
    <template v-else>
      <h1 class="account-title">회원가입</h1>
      <p class="account-switch">
        이미 계정이 있으신가요? <RouterLink to="/login">로그인</RouterLink>
      </p>
      <form @submit.prevent="signup" novalidate @input="message = ''">
        <fieldset class="account-fields" :disabled="busy">
          <AccountField
            v-for="input in inputs"
            :key="input.id"
            v-bind="input"
            v-model="fields[input.id]"
            :error="errorFor(input.id)"
            @blur="touched[input.id] = true"
          />
          <p v-if="message" role="alert" class="account-error">{{ message }}</p>
          <button type="submit" class="account-submit">
            {{ busy ? '가입 처리 중…' : '회원가입' }}
          </button>
        </fieldset>
      </form>
    </template>
  </AccountLayout>
</template>
