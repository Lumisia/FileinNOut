<script setup>
import SidebarMascot from '@/components/mascot/SidebarMascot.vue'
import './account.css'
</script>

<template>
  <main class="account-page">
    <div class="account-sky">
      <RouterLink class="sky-brand" to="/" aria-label="FileInNOut 소개">
        <img src="@/assets/sky/brand.png" alt="" />FileInNOut
      </RouterLink>
      <div class="account-art" aria-hidden="true">
        <p>파일부터 대화까지,<br />한곳에</p>
        <div class="sky-orbit">
          <svg viewBox="0 0 580 300" fill="none">
            <path
              d="M91 54C-39 92 27 207 165 192S564 134 558 212Q555 238 497 249"
              stroke="white"
              stroke-width="2"
              stroke-linecap="round"
              stroke-dasharray="6 9"
            />
            <defs>
              <path
                id="sky-glint"
                d="M0 -14 Q1 0 14 0 Q0 1 0 14 Q-1 0 -14 0 Q0 -1 0 -14"
                fill="white"
              />
            </defs>
            <use href="#sky-glint" x="152" y="50" />
            <use href="#sky-glint" transform="translate(460 215) scale(.75)" />
            <use href="#sky-glint" transform="translate(399 30) scale(.56)" />
            <use href="#sky-glint" transform="translate(50 232) scale(.6)" />
          </svg>
          <img class="sky-folder" src="@/assets/sky/folder.png" alt="" />
          <img class="sky-write" src="@/assets/sky/write.png" alt="" />
          <img class="sky-chat" src="@/assets/sky/chat.png" alt="" />
          <img class="sky-done" src="@/assets/sky/done.png" alt="" />
          <SidebarMascot active hero />
        </div>
      </div>
      <svg class="banks" viewBox="0 0 1440 510" preserveAspectRatio="none" aria-hidden="true">
        <defs>
          <linearGradient id="sky-far" x2="0" y2="1">
            <stop stop-color="#fafdff" stop-opacity=".65" />
            <stop offset="1" stop-color="#fff" stop-opacity="0" />
          </linearGradient>
          <linearGradient id="sky-near" x2="0" y2="1">
            <stop stop-color="white" stop-opacity=".97" />
            <stop offset="1" stop-color="#f9fcff" />
          </linearGradient>
        </defs>
        <path
          fill="url(#sky-far)"
          d="M-20 104Q109 96 156 196Q256 159 307 258Q414 227 470 330L572 507H-20ZM1460 51Q1315 46 1283 159Q1143 130 1107 286Q1000 269 941 412L799 510H1460Z"
        />
        <path
          fill="url(#sky-near)"
          d="M-20 220Q130 218 212 333Q365 288 423 390Q560 366 614 515H-20ZM1460 223Q1330 213 1256 317Q1092 256 1021 390Q885 361 813 515H1460Z"
        />
      </svg>
    </div>
    <div class="account-work">
      <div class="account-column"><slot /></div>
    </div>
  </main>
</template>
