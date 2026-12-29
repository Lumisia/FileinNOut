<script setup>
import { ref } from 'vue'
defineProps({
  id: { type: String, required: true },
  label: { type: String, required: true },
  type: { type: String, default: 'text' },
  autocomplete: String,
  placeholder: String,
  hint: String,
  error: String,
})
const value = defineModel({ type: String, required: true })
defineEmits(['blur'])
const revealed = ref(false)
</script>
<template>
  <div class="account-field">
    <label :for="id">{{ label }}</label>
    <div class="account-input" :class="{ invalid: error }">
      <input
        :id="id"
        v-model="value"
        :name="id"
        :type="revealed ? 'text' : type"
        :autocomplete="autocomplete"
        :placeholder="placeholder"
        required
        :aria-invalid="!!error"
        :aria-describedby="error || hint ? id + '-help' : undefined"
        @blur="$emit('blur')"
      />
      <button
        v-if="type === 'password'"
        type="button"
        :aria-label="label + (revealed ? ' 숨기기' : ' 보기')"
        @click="revealed = !revealed"
      >
        <svg
          width="21"
          height="21"
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.7"
          stroke-linecap="round"
          aria-hidden="true"
        >
          <path d="M2 12Q12 -3 22 12Q12 27 2 12Z" />
          <circle cx="12" cy="12" r="3.15" />
          <path v-if="revealed" d="m3 3 18 18" />
        </svg>
      </button>
    </div>
    <p
      v-if="error || hint"
      :id="id + '-help'"
      :class="{ 'account-error': error }"
      aria-live="polite"
    >
      {{ error || hint }}
    </p>
  </div>
</template>
