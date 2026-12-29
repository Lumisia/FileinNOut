<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { usePreferredReducedMotion } from '@vueuse/core'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/useAuthStore'
import { useDialog } from '@/composables/useDialog'
import IntrodHeader from '@/components/IntrodHeader.vue'
import SidebarMascot from '@/components/mascot/SidebarMascot.vue'
import pencil from '@/assets/sky/pencil.png'
import { useIntroMotion } from './intro/useIntroMotion'

const auth = useAuthStore()
const router = useRouter()
const { confirm } = useDialog()
const signedIn = computed(() => Boolean(auth.token))
const destination = computed(() => (signedIn.value ? '/main/home' : '/login'))
const action = computed(() => (signedIn.value ? '홈으로 가기' : '데모 체험하기'))
const intro = ref(null)
const reduced = usePreferredReducedMotion()
const paused = ref(false)
watch(
  reduced,
  (value) => {
    paused.value = value === 'reduce'
  },
  { immediate: true },
)
const motionLabel = computed(() => (paused.value ? '움직임 켜기' : '움직임 멈추기'))
const uploaded = ref(false)
const replied = ref(false)

onMounted(() => document.documentElement.classList.remove('dark'))
useIntroMotion(intro, paused)

async function logout() {
  if (
    await confirm({ title: '로그아웃', message: '로그아웃하시겠습니까?', confirmText: '로그아웃' })
  ) {
    await auth.logout()
    await router.push('/login')
  }
}
</script>

<template>
  <div ref="intro" class="intro-page" :class="{ paused, travelling: !paused }">
    <svg class="defs" xmlns="http://www.w3.org/2000/svg" aria-hidden="true">
      <defs>
        <symbol id="arrow" viewBox="0 0 24 24"><path d="M5 12h14m-6-6 6 6-6 6" /></symbol>
        <symbol id="play" viewBox="0 0 24 24">
          <path
            fill="currentColor"
            stroke="none"
            d="M6 5.2a1.4 1.4 0 0 1 2.1-1.3l11 6.8a1.5 1.5 0 0 1 0 2.6l-11 6.8A1.4 1.4 0 0 1 6 19Z"
          />
        </symbol>
        <symbol id="pause" viewBox="0 0 24 24">
          <path stroke-width="4" d="M8 6v12m8-12v12" />
        </symbol>
        <symbol id="tick" viewBox="0 0 24 24"><path d="m5 12 5 5L20 6" /></symbol>
        <symbol id="up" viewBox="0 0 24 24">
          <path d="M12 16V3m-5 5 5-5 5 5M4 15v4a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-4" />
        </symbol>
        <symbol id="sheet" viewBox="0 0 24 24">
          <path d="M5 3h9l5 5v13H5zM13 3v6h6M9 13h6M9 17h4" />
        </symbol>
        <symbol id="pic" viewBox="0 0 24 24">
          <rect x="3" y="4" width="18" height="16" rx="3" />
          <path d="m4 17 5-5 4 4 3-3 5 5" />
          <circle cx="15" cy="9" r="1" />
        </symbol>
        <symbol id="send" viewBox="0 0 24 24"><path d="M21 3 10 14m11-11-7 18-4-7-7-4z" /></symbol>
        <symbol id="cursor" viewBox="0 0 24 24">
          <path
            fill="currentColor"
            stroke="white"
            stroke-width="1.4"
            d="M3 2 10 21 13.5 13 22 10Z"
          />
        </symbol>
        <symbol id="star" viewBox="0 0 40 40">
          <path
            fill="currentColor"
            d="M20 0C23 14 25 17 40 20 25 23 23 26 20 40 17 26 15 23 0 20 15 17 17 14 20 0Z"
          />
        </symbol>
      </defs>
    </svg>
    <RouterLink class="skip" to="#files">기능 소개로 건너뛰기</RouterLink>
    <main>
      <div class="subject" role="img" aria-label="파란 노트를 안은 구름">
        <SidebarMascot hero blink :active="!paused" />
      </div>
      <div class="sky" id="top">
        <svg class="banks" viewBox="0 0 1440 510" preserveAspectRatio="none" aria-hidden="true">
          <defs>
            <linearGradient id="far" x2="0" y2="1">
              <stop stop-color="#fafdff" stop-opacity=".65" />
              <stop offset="1" stop-color="#fff" stop-opacity="0" />
            </linearGradient>
            <linearGradient id="near" x2="0" y2="1">
              <stop stop-color="white" stop-opacity=".97" />
              <stop offset="1" stop-color="#f9fcff" />
            </linearGradient>
          </defs>
          <path
            fill="url(#far)"
            d="M-20 104Q109 96 156 196Q256 159 307 258Q414 227 470 330L572 507H-20ZM1460 51Q1315 46 1283 159Q1143 130 1107 286Q1000 269 941 412L799 510H1460Z"
          />
          <path
            fill="url(#near)"
            d="M-20 220Q130 218 212 333Q365 288 423 390Q560 366 614 515H-20ZM1460 223Q1330 213 1256 317Q1092 256 1021 390Q885 361 813 515H1460Z"
          />
        </svg>
        <IntrodHeader>
          <RouterLink class="demo" :to="destination"
            >{{ action }}<svg class="line" aria-hidden="true"><use href="#arrow" /></svg
          ></RouterLink>
        </IntrodHeader>
        <section class="hero" aria-labelledby="headline">
          <div class="lead">
            <h1 id="headline">파일부터 대화까지, <span>한곳에</span></h1>
            <p>
              파일을 공유하고 문서를 함께 쓰면서<br class="mobile" />
              팀원들과 바로 대화하세요.
            </p>
          </div>
          <div class="scene">
            <svg class="route" viewBox="0 0 1000 410" aria-hidden="true" preserveAspectRatio="none">
              <path
                d="M75 118C-4 154 57 240 195 254S332 230 395 213M599 200C756 215 932 181 934 264Q936 292 886 312"
              />
            </svg>
            <svg class="glint g1" aria-hidden="true"><use href="#star" /></svg>
            <svg class="glint g2" aria-hidden="true"><use href="#star" /></svg>
            <svg class="glint g3" aria-hidden="true"><use href="#star" /></svg>
            <svg class="glint g4" aria-hidden="true"><use href="#star" /></svg>
            <div class="origin" aria-hidden="true"></div>
            <RouterLink class="sat sat0" to="#files" aria-label="파일 관리 보기">
              <span class="piece" aria-hidden="true">
                <img alt="" src="@/assets/sky/folderBack.png" />
                <span class="slip"></span><span class="slip"></span><span class="slip"></span>
                <img alt="" class="flap" src="@/assets/sky/pocket.png" />
              </span>
            </RouterLink>
            <RouterLink class="sat sat1" to="#docs" aria-label="공동 편집 보기">
              <span class="piece" aria-hidden="true">
                <img alt="" src="@/assets/sky/paper.png" />
                <svg viewBox="0 0 440 440" class="writing">
                  <g
                    class="ink"
                    fill="none"
                    stroke="#7046cf"
                    stroke-linejoin="round"
                    stroke-linecap="round"
                    stroke-width="10"
                  >
                    <path d="M122 271 Q147 262 173 271" />
                    <path d="M150 270 Q141 292 131 321" />
                    <path d="M123 295 Q142 292 159 296" />
                    <path d="M180 281 l1 -1" />
                    <path
                      d="M174 298 Q153 341 186 320 C205 308 236 267 214 272 C200 275 186 328 201 331 Q212 336 225 321 C236 305 255 306 248 319 Q242 328 222 325 Q218 349 265 327"
                    />
                  </g>
                  <image class="pen" :href="pencil" width="440" height="440" />
                </svg>
              </span>
            </RouterLink>
            <RouterLink class="sat sat2" to="#talk" aria-label="팀 채팅 보기">
              <span class="piece" aria-hidden="true">
                <img alt="" src="@/assets/sky/chat.png" />
                <span class="unread">1</span>
              </span>
            </RouterLink>
            <RouterLink class="sat sat3" to="#docs" aria-label="공동 편집의 준비 목록 보기">
              <span class="piece" aria-hidden="true">
                <img alt="" src="@/assets/sky/disc.png" />
                <svg viewBox="0 0 440 440">
                  <path
                    class="checkmark"
                    d="M158 230 L202 258 L258 174"
                    fill="none"
                    stroke="#fff"
                    stroke-width="32"
                    stroke-linecap="round"
                    stroke-linejoin="round"
                    pathLength="1"
                  />
                </svg>
              </span>
            </RouterLink>
          </div>
          <RouterLink to="#files" class="down"
            >기능 둘러보기<svg class="line" aria-hidden="true"><use href="#arrow" /></svg
          ></RouterLink>
          <button
            id="motion"
            type="button"
            :aria-label="motionLabel"
            :title="motionLabel"
            @click="paused = !paused"
          >
            <svg class="line" aria-hidden="true"><use :href="paused ? '#play' : '#pause'" /></svg>
          </button>
        </section>
      </div>
      <div class="story">
        <div class="rail" aria-hidden="true"><div></div></div>
        <section class="chapter" id="files" aria-labelledby="storage">
          <div class="copy">
            <h2 id="storage">자료를 모아<br />팀에 공유하세요</h2>
            <p>
              워크숍 장소 사진과 견적서를 드라이브에 올려두세요. 폴더별로 정리하고, 필요한 파일을
              검색해서 팀원과 공유할 수 있어요.
            </p>
          </div>
          <div class="sample drive" role="group" aria-label="워크숍 준비 예시 1, 파일 업로드 체험">
            <img alt="" src="@/assets/sky/folder.png" />
            <h3>봄 워크숍</h3>
            <div class="file">
              <svg class="line" aria-hidden="true"><use href="#sheet" /></svg>장소 견적서.pdf<small
                >2.4 MB</small
              >
            </div>
            <div class="file" id="photo" v-show="uploaded">
              <svg class="line" aria-hidden="true"><use href="#pic" /></svg>잔디마당.jpg<small
                >1.8 MB</small
              >
            </div>
            <button
              type="button"
              class="example"
              id="upload"
              :aria-pressed="uploaded"
              @click="uploaded = !uploaded"
            >
              <svg class="line" aria-hidden="true"><use :href="uploaded ? '#tick' : '#up'" /></svg
              ><span>{{ uploaded ? '사진 올리기 취소' : '예시 사진 올려보기' }}</span>
            </button>
          </div>
          <div class="node" aria-hidden="true"></div>
        </section>
        <section class="chapter" id="docs" aria-labelledby="writing">
          <div class="copy">
            <h2 id="writing">같은 문서를<br />동시에 편집하세요</h2>
            <p>
              한 사람이 일정을 쓰는 동안 다른 사람은 준비물을 정리해요. 수정한 내용은 실시간으로
              보이고, 이전 버전과 비교하거나 되돌릴 수 있어요.
            </p>
          </div>
          <div class="sample editor" role="group" aria-label="워크숍 준비 예시 2, 할 일 체크 체험">
            <img alt="" src="@/assets/sky/write.png" />
            <h3>워크숍 준비 목록</h3>
            <label><input type="checkbox" checked /><span>장소 예약하기</span></label>
            <label><input type="checkbox" /><span>점심 메뉴 정하기</span></label>
            <label><input type="checkbox" /><span>돗자리 챙기기</span></label>
            <div class="coauthor" aria-hidden="true">
              <svg><use href="#cursor" /></svg>민지
            </div>
          </div>
          <div class="node" aria-hidden="true"></div>
        </section>
        <section class="chapter" id="talk" aria-labelledby="chat">
          <div class="copy">
            <h2 id="chat">의견은 바로<br />팀 채팅에서 나누세요</h2>
            <p>
              워크숍 준비방에서 변경된 일정을 알려주세요. 팀원들과 대화하고, 새 소식은 실시간
              알림으로 확인할 수 있어요.
            </p>
          </div>
          <div class="sample chat" role="group" aria-label="워크숍 준비 예시 3, 채팅 답장 체험">
            <img alt="" src="@/assets/sky/chat.png" />
            <h3>워크숍 준비방</h3>
            <span class="person">민지</span>
            <div class="msg">출발 시간이 10시로 바뀌었어요!</div>
            <div class="reply" id="reply" v-show="replied">일정표에 반영했어요!</div>
            <button
              type="button"
              class="example"
              id="send-example"
              :aria-pressed="replied"
              @click="replied = !replied"
            >
              <svg class="line" aria-hidden="true"><use :href="replied ? '#tick' : '#send'" /></svg
              ><span>{{ replied ? '답장 취소' : '예시 답장 보내보기' }}</span>
            </button>
          </div>
          <div class="node" aria-hidden="true"></div>
        </section>
      </div>
      <section class="outro" aria-labelledby="next">
        <img width="175" height="105" alt="" src="@/assets/sky/brand.png" />
        <h2 id="next">직접 써보세요</h2>
        <p v-if="signedIn">홈에서 파일을 올리고 팀원들과 함께 문서를 편집해 보세요.</p>
        <p v-else>로그인 화면에서 데모 계정을 고르면 가입 없이 체험할 수 있어요.</p>
        <RouterLink class="demo" :to="destination"
          >{{ action }}<svg class="line" aria-hidden="true"><use href="#arrow" /></svg
        ></RouterLink>
      </section>
    </main>
    <footer>
      <RouterLink class="brand" to="#top"
        ><img src="@/assets/sky/brand.png" alt="" />FileInNOut</RouterLink
      >
      <div class="links">
        <RouterLink to="/payment">요금제</RouterLink>
        <button v-if="signedIn" type="button" @click="logout">로그아웃</button>
        <template v-else>
          <RouterLink to="/login">로그인</RouterLink>
          <RouterLink to="/signup">회원가입</RouterLink>
        </template>
      </div>
      <RouterLink class="top" to="#top"
        >맨 위로<svg class="line" aria-hidden="true"><use href="#arrow" /></svg
      ></RouterLink>
    </footer>
  </div>
</template>
<style scoped src="./intro/intro.css"></style>
