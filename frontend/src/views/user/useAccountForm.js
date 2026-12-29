import { computed, nextTick, reactive, ref } from 'vue'

export function useAccountForm(signup = false) {
  const fields = reactive({ email: '', password: '', name: '', confirm: '' })
  const busy = ref(false)
  const message = ref('')
  const touched = reactive({})
  const errors = computed(() => {
    const result = {}
    if (signup && !/^(?=.*[a-zA-Z])(?=.*\d)[a-zA-Z\d]{2,12}$/.test(fields.name.trim()))
      result.name = '영문과 숫자를 조합해 2~12자로 입력해 주세요.'
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(fields.email.trim()))
      result.email = '이메일 주소를 확인해 주세요.'
    if (!fields.password) result.password = '비밀번호를 입력해 주세요.'
    else if (
      signup &&
      !/^(?=.*[A-Za-z])(?=.*\d)(?=.*[@$!%*?&])[A-Za-z\d@$!%*?&]{8,}$/.test(fields.password)
    )
      result.password = '영문, 숫자, 특수문자(@$!%*?&)를 모두 포함해 8자 이상 입력해 주세요.'
    if (signup && (!fields.confirm || fields.confirm !== fields.password))
      result.confirm = '비밀번호를 똑같이 한 번 더 입력해 주세요.'
    return result
  })

  function validate(form) {
    if (busy.value) return false
    message.value = ''
    const invalid = Object.keys(errors.value)
    for (const field of invalid) touched[field] = true
    if (invalid.length) nextTick(() => form.elements.namedItem(invalid[0])?.focus())
    return invalid.length === 0
  }

  return {
    fields,
    message,
    busy,
    touched,
    validate,
    errorFor: (key) => (touched[key] ? errors.value[key] : ''),
  }
}
