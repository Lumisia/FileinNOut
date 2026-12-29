<script setup>
import AccountLayout from './AccountLayout.vue'
const help = [
  [
    '가입한 이메일을 잊으셨나요?',
    '사용하는 메일함에서 FileInNOut을 검색해 보세요. 가입 인증 메일을 받은 주소가 로그인 이메일이에요.',
  ],
  [
    '비밀번호를 잊으셨나요?',
    '브라우저의 비밀번호 관리자에서 이 사이트에 저장한 계정을 확인해 보세요. 이메일, 문자, OTP를 통한 비밀번호 재설정은 준비 중이에요.',
  ],
  [
    '소셜 계정으로 가입하셨나요?',
    '로그인 화면에서 처음 가입할 때 선택한 Google 또는 네이버 버튼을 눌러 주세요. 소셜 계정의 비밀번호는 해당 서비스에서 변경할 수 있어요.',
  ],
]
</script>
<template>
  <AccountLayout>
    <h1 class="account-title">계정 찾기</h1>
    <p class="account-switch">처음 가입한 방법에 따라 계정을 확인해 보세요.</p>
    <div class="account-guides">
      <details v-for="[question, answer] in help" :key="question" name="help">
        <summary>
          {{ question
          }}<svg
            width="18"
            height="18"
            viewBox="0 0 20 20"
            fill="none"
            stroke="currentColor"
            stroke-width="2"
            aria-hidden="true"
          >
            <path d="m5 8 5 5 5-5" />
          </svg>
        </summary>
        <p>{{ answer }}</p>
      </details>
    </div>
    <RouterLink class="account-submit" to="/login">로그인으로 돌아가기</RouterLink>
  </AccountLayout>
</template>
