<script setup>
import { useMediaQuery, useEventListener } from '@vueuse/core'
import { useFocusTrap } from '@/composables/useFocusTrap'
import { watch, computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { useRouter, useRoute } from 'vue-router';
import FileUpload from '@/components/function/FilesUploadWidget.vue';
import loadpost from '@/components/workspace/loadpost';
import { useFileStore } from '@/stores/useFileStore';
import { useAuthStore } from '@/stores/useAuthStore';
import postApi from '@/api/postApi';
import { useToastStore } from '@/stores/useToastStore';
import { useDialog } from '@/composables/useDialog';
import ShareModal from '@/views/workspace/ShareModal.vue';
import RoleModal from '@/views/workspace/RoleModal.vue';
import SidebarMascot from '@/components/mascot/SidebarMascot.vue';

const authStore = useAuthStore()
const fileStore = useFileStore()
const toast = useToastStore()
const { confirm } = useDialog()
const compact = useMediaQuery('(max-width: 940px)')
const isSidebarOpen = ref(!compact.value)
watch(compact, small => { isSidebarOpen.value = !small })
useEventListener(window, 'open-file-upload', () => { isSidebarOpen.value = true })
const openMenuId = ref(null) // 현재 열려있는 메뉴의 ID 관리

// 공유 모달 관련 상태
const isShareModalOpen = ref(false);
const targetPostIdx = ref(null);
const targetPostUuid = ref('');

// 권한 설정 모달 관련 상태
const isRoleModalOpen = ref(false);
const navigation = ref(null)
useFocusTrap(() => compact.value && isSidebarOpen.value && !isShareModalOpen.value && !isRoleModalOpen.value, navigation, {
  onEsc: () => { isSidebarOpen.value = false },
})
const roleDataList = ref([]);

// 1. loadpost에서 정의된 상태와 함수를 가져옵니다.
const { 
  personalItems, 
  sharedItems, 
  isPersonalOpen, 
  isSharedOpen, 
  side_list 
} = loadpost;

const scrollToTop = () => {
  if (compact.value) isSidebarOpen.value = false
  document.querySelector('.main-content')?.scrollTo({ top: 0 })
}

// ✅ SSE: 협업 페이지 타이틀 실시간 반영 핵심 로직
const handleSseTitleUpdated = (evt) => {
  const updatedData = evt?.detail || {}
  const postId = Number(updatedData?.postId)
  const newTitle = updatedData?.title

  if (!postId || !newTitle) return;

  console.log(`[SSE Vue] 타이틀 업데이트 감지: 게시글 ${postId} -> ${newTitle}`);

  // 1. 협업 페이지(sharedItems) 리스트에서 해당 게시글 찾아서 제목 변경
  if (sharedItems.value) {
    sharedItems.value = sharedItems.value.map((item) => {
      if (Number(item?.post_idx) === postId) {
        return { ...item, title: newTitle }
      }
      return item
    })
  }

  // 2. 혹시 본인이 만든 페이지(personalItems)를 공유 중일 수 있으므로 여기도 같이 갱신
  if (personalItems.value) {
    personalItems.value = personalItems.value.map((item) => {
      if (Number(item?.post_idx) === postId) {
        return { ...item, title: newTitle }
      }
      return item
    })
  }
}

// 메뉴 토글 함수 (이벤트 전파 방지 포함)
const toggleMenu = (event, idx) => {
  event.stopPropagation();
  openMenuId.value = openMenuId.value === idx ? null : idx;
}

// 외부 클릭 시 메뉴 닫기
const closeMenu = () => {
  openMenuId.value = null;
}

onMounted(() => {
  side_list();
  window.addEventListener('sse-title-updated', handleSseTitleUpdated)
  window.addEventListener('click', closeMenu);
})

onBeforeUnmount(() => {
  window.removeEventListener('sse-title-updated', handleSseTitleUpdated)
  window.removeEventListener('click', closeMenu);
})
 
// 사이드바 토글 함수
const toggleSidebar = () => {
  isSidebarOpen.value = !isSidebarOpen.value
}

const isAdministrator = computed(() => {
  const email = String(authStore.user?.email || '').toLowerCase()
  const role = String(authStore.user?.role || '').toUpperCase()

  return (
    Boolean(fileStore.planCapabilities?.adminAccount) ||
    role.includes('ADMIN') ||
    email === 'administrator@administrator.adm'
  )
})

const router = useRouter();
const route = useRoute();
watch(() => route.fullPath, () => {
  if (compact.value) isSidebarOpen.value = false
})

const goToPost = async (idx) => {
  if (!idx) return;

  // 현재 보고 있는 페이지와 동일한 idx를 클릭하면 새로고침 X
  if (String(route.params.id) === String(idx)) {
    return;
  }

  if (typeof window.__activeEditorDestroy === 'function') {
    window.__activeEditorDestroy();
    window.__activeEditorDestroy = null;
  }
  setTimeout(() => {
    router.push(`/workspace/read/${idx}`);
  }, 10);
};
// 1. 선택된 게시글의 상태를 저장할 ref 추가
const targetPostStatus = ref('Private');

// 메뉴 액션 함수들
const handleAction = async (action, idx) => {
  if (action === 'delete') {
    if (await confirm({ title: '페이지 삭제', message: '정말로 이 페이지를 삭제하시겠습니까?', confirmText: '삭제', danger: true })) {
      await postApi.deletePost(idx); 
      await side_list(); 
      router.push({ name: 'home' });
    }
  } else if (action === 'listDelete') {
    // ✨ [추가] 목록 삭제 기능 (본인이 ADMIN이 아닐 때 리스트에서 제거)
    if (await confirm({ title: '목록에서 삭제', message: '이 페이지를 내 목록에서 삭제하시겠습니까?', confirmText: '삭제', danger: true })) {
      try {
        await postApi.list_delete(idx); // api.post(`/workspace/delete/list/${idx}`) 호출
        await side_list(); 
        router.push({ name: 'home' });
      } catch (error) {
        console.error(error);
        toast.error('목록 삭제 중 오류가 발생했습니다.');
      }
    }
  } else if (action === 'share') {
    const allItems = [...personalItems.value, ...sharedItems.value];
    const selectedItem = allItems.find(item => item.post_idx === idx);

    targetPostIdx.value = idx;
    targetPostUuid.value = selectedItem ? (selectedItem.uuid || selectedItem.UUID) : ''; 
    targetPostStatus.value = selectedItem ? selectedItem.status : 'Private';
    isShareModalOpen.value = true;
  } else if (action === 'settings') {
    try {
      targetPostIdx.value = idx;
      const response = await postApi.loadRole(idx);
      const fetchedRoles = response.result ? response.result.body : response;
      roleDataList.value = Array.isArray(fetchedRoles) ? fetchedRoles : [];
      isRoleModalOpen.value = true;
    } catch (error) {
      console.error('Role list fetch error:', error);
      toast.error('권한 정보를 불러오는데 실패했습니다.');
    }
  }
  openMenuId.value = null;
}
</script>

<template>
  <div ref="navigation" class="relative work-nav" :class="{ expanded:isSidebarOpen }">
    <button v-if="compact" :inert="!isSidebarOpen" type="button" tabindex="-1" class="nav-curtain" aria-label="메뉴 닫기" @click="toggleSidebar"></button>
    <ShareModal 
      :is-open="isShareModalOpen" 
      :post-idx="targetPostIdx"
      :uuid="targetPostUuid" 
      :initial-status="targetPostStatus" 
      @close="isShareModalOpen = false"
    />
    <RoleModal
      :is-open="isRoleModalOpen"
      :post-idx="targetPostIdx"
      :initial-roles="roleDataList"
      @close="isRoleModalOpen = false"
    />

    <aside id="workspace-navigation" :inert="!isSidebarOpen">
      <div class="h-full flex flex-col">
        <RouterLink
          :to="{ name: 'home' }"
          class="workspace-brand flex items-center justify-center shrink-0 no-underline transition-opacity hover:opacity-80"
          aria-label="FileInNOut 홈"
          @click="scrollToTop"
        >
          <SidebarMascot :active="isSidebarOpen" />
        </RouterLink>

        <div class="px-6 mb-4 overflow-visible relative z-[100]">
          <FileUpload />
        </div>

        <nav aria-label="파일과 문서" class="flex-1 px-3 overflow-y-auto custom-scrollbar">
          <div class="mb-6">
            <RouterLink
              :to="{ name: 'home' }"
              class="w-full flex items-center gap-3.5 px-3 py-2.5 text-sm text-[var(--text-secondary)] rounded-xl transition-all duration-200 hover:bg-[var(--bg-input)] hover:text-[var(--text-main)] no-underline"
              active-class="current-location"
            >
              <i class="fa-solid fa-house w-5 text-center flex-shrink-0 text-lg"></i>
              <span>홈</span>
            </RouterLink>

            <RouterLink
              :to="{ name: 'shareFile' }"
              class="w-full flex items-center gap-3.5 px-3 py-2.5 text-sm text-[var(--text-secondary)] rounded-xl transition-all duration-200 hover:bg-[var(--bg-input)] hover:text-[var(--text-main)] no-underline"
              active-class="current-location"
            >
              <i class="fa-solid fa-people-group w-5 text-center flex-shrink-0 text-lg"></i>
              <span>공유 파일</span>
            </RouterLink>

            <RouterLink
              :to="{ name: 'recentFile' }"
              class="w-full flex items-center gap-3.5 px-3 py-2.5 text-sm text-[var(--text-secondary)] rounded-xl transition-all duration-200 hover:bg-[var(--bg-input)] hover:text-[var(--text-main)] no-underline"
              active-class="current-location"
            >
              <i class="fa-solid fa-clock w-5 text-center flex-shrink-0 text-lg"></i>
              <span>최근 파일</span>
            </RouterLink>
          </div>

          <div class="border-t border-[var(--border-color)] my-4 mx-2"></div>

          <div>
            <div class="flex items-center justify-between px-4 py-2 rounded-lg transition-colors duration-200 hover:bg-[var(--bg-input)] group">
              <button
                type="button"
                @click="isPersonalOpen = !isPersonalOpen"
                :aria-expanded="isPersonalOpen"
                class="flex flex-1 min-w-0 items-center justify-between gap-2 text-left cursor-pointer"
              >
                <h3 class="text-xs font-bold text-[var(--text-muted)] uppercase tracking-wider">개인 페이지</h3>
                <i class="fa-solid fa-chevron-down section-chevron transition-transform duration-200" aria-hidden="true" :class="{ 'rotate-180': !isPersonalOpen }"></i>
              </button>
              <RouterLink
                :to="{ name: 'workspace' }"
                class="create-workspace ml-2 shrink-0 rounded hover:bg-[var(--bg-input)]"
                aria-label="새 워크스페이스 만들기"
                @click.stop
              >
                <i class="fa-solid fa-plus" aria-hidden="true"></i>
              </RouterLink>
            </div>

            <div v-show="isPersonalOpen" class="mt-1 space-y-1 px-2">
              <template v-if="personalItems.length > 0">
                <div v-for="item in personalItems" :key="item.post_idx" class="group relative px-3 py-2 text-sm text-[var(--text-secondary)] rounded-xl flex items-center justify-between transition-all duration-200 hover:bg-[var(--bg-input)] hover:text-[var(--text-main)]">
                  <button type="button" @click="goToPost(item.post_idx)" class="flex flex-1 min-w-0 items-center gap-3 overflow-hidden text-left cursor-pointer">
                    <i class="fa-solid fa-file-lines w-4 text-center opacity-70 flex-shrink-0" aria-hidden="true"></i>
                    <span class="truncate">{{ item.title }}</span>
                  </button>
                  <button type="button" @click="toggleMenu($event, item.post_idx)" :aria-label="`${item.title} 더보기`" aria-haspopup="true" :aria-expanded="openMenuId === item.post_idx" class="opacity-0 group-hover:opacity-100 p-1 hover:bg-gray-200 dark:hover:bg-gray-700 rounded transition-all">
                    <i class="fa-solid fa-ellipsis text-xs" aria-hidden="true"></i>
                  </button>
                  <div v-if="openMenuId === item.post_idx" class="absolute right-2 top-10 w-32 bg-[var(--bg-main)] border border-[var(--border-color)] rounded-lg shadow-xl z-[110] py-1 overflow-hidden">
                    <button v-if="item.level === 'ADMIN'" @click.stop="handleAction('share', item.post_idx)" class="w-full text-left px-4 py-2 text-xs hover:bg-[var(--bg-input)] transition-colors flex items-center gap-2">
                      <i class="fa-solid fa-share-nodes w-3"></i> 공유
                    </button>
                    <button v-if="item.level === 'ADMIN'" @click.stop="handleAction('settings', item.post_idx)" class="w-full text-left px-4 py-2 text-xs hover:bg-[var(--bg-input)] transition-colors flex items-center gap-2">
                      <i class="fa-solid fa-lock w-3"></i> 권한 설정
                    </button>
                    
                    <button v-if="item.level !== 'ADMIN'" @click.stop="handleAction('listDelete', item.post_idx)" class="w-full text-left px-4 py-2 text-xs text-orange-500 hover:bg-orange-50 dark:hover:bg-orange-900/20 transition-colors flex items-center gap-2">
                      <i class="fa-solid fa-rectangle-xmark w-3"></i> 목록 삭제
                    </button>

                    <div v-if="item.level === 'ADMIN'" class="border-t border-[var(--border-color)] my-1"></div>
                    <button v-if="item.level === 'ADMIN'" @click.stop="handleAction('delete', item.post_idx)" class="w-full text-left px-4 py-2 text-xs text-red-500 hover:bg-red-50 dark:hover:bg-red-900/20 transition-colors flex items-center gap-2">
                      <i class="fa-solid fa-trash w-3"></i> 삭제
                    </button>
                  </div>
                </div>
              </template>
              <div v-else class="nav-note">추가 버튼으로 첫 문서를 만들어 보세요.</div>
            </div>
          </div>

          <div>
            <button
              type="button"
              @click="isSharedOpen = !isSharedOpen"
              :aria-expanded="isSharedOpen"
              class="w-full flex items-center justify-between px-4 py-2 cursor-pointer rounded-lg transition-colors duration-200 hover:bg-[var(--bg-input)] text-left"
            >
              <h3 class="text-xs font-bold text-[var(--text-muted)] uppercase tracking-wider">협업 페이지</h3>
              <i class="fa-solid fa-chevron-down section-chevron transition-transform duration-200" aria-hidden="true" :class="{ 'rotate-180': !isSharedOpen }"></i>
            </button>
            <div v-show="isSharedOpen" class="mt-1 space-y-1 px-2">
              <template v-if="sharedItems.length > 0">
                <div v-for="team in sharedItems" :key="team.post_idx" class="group relative px-3 py-2 text-sm text-[var(--text-secondary)] rounded-xl flex items-center justify-between transition-all duration-200 hover:bg-[var(--bg-input)] hover:text-[var(--text-main)]">
                  <button type="button" @click="goToPost(team.post_idx)" class="flex flex-1 min-w-0 items-center gap-3 overflow-hidden text-left cursor-pointer">
                    <i class="fa-solid fa-file-lines w-4 text-center opacity-70 flex-shrink-0" aria-hidden="true"></i>
                    <span class="truncate">{{ team.title }}</span>
                  </button>
                  <button type="button" @click="toggleMenu($event, team.post_idx)" :aria-label="`${team.title} 더보기`" aria-haspopup="true" :aria-expanded="openMenuId === team.post_idx" class="opacity-0 group-hover:opacity-100 p-1 hover:bg-gray-200 dark:hover:bg-gray-700 rounded transition-all">
                    <i class="fa-solid fa-ellipsis text-xs" aria-hidden="true"></i>
                  </button>
                  <div v-if="openMenuId === team.post_idx" class="absolute right-2 top-10 w-32 bg-[var(--bg-main)] border border-[var(--border-color)] rounded-lg shadow-xl z-[110] py-1 overflow-hidden">
                    <button v-if="team.level === 'ADMIN'" @click.stop="handleAction('share', team.post_idx)" class="w-full text-left px-4 py-2 text-xs hover:bg-[var(--bg-input)] transition-colors flex items-center gap-2">
                      <i class="fa-solid fa-share-nodes w-3"></i> 공유
                    </button>
                    <button v-if="team.level === 'ADMIN'" @click.stop="handleAction('settings', team.post_idx)" class="w-full text-left px-4 py-2 text-xs hover:bg-[var(--bg-input)] transition-colors flex items-center gap-2">
                      <i class="fa-solid fa-lock w-3"></i> 권한 설정
                    </button>

                    <button v-if="team.level !== 'ADMIN'" @click.stop="handleAction('listDelete', team.post_idx)" class="w-full text-left px-4 py-2 text-xs text-orange-500 hover:bg-orange-50 dark:hover:bg-orange-900/20 transition-colors flex items-center gap-2">
                      <i class="fa-solid fa-rectangle-xmark w-3"></i> 목록 삭제
                    </button>

                    <div v-if="team.level === 'ADMIN'" class="border-t border-[var(--border-color)] my-1"></div>
                    <button v-if="team.level === 'ADMIN'" @click.stop="handleAction('delete', team.post_idx)" class="w-full text-left px-4 py-2 text-xs text-red-500 hover:bg-red-50 dark:hover:bg-red-900/20 transition-colors flex items-center gap-2">
                      <i class="fa-solid fa-trash w-3"></i> 삭제
                    </button>
                  </div>
                </div>
              </template>
              <div v-else class="nav-note">초대받은 협업 문서가 여기에 표시됩니다.</div>
            </div>
          </div>

          <div class="border-t border-[var(--border-color)] my-4 mx-2"></div>
          
          <div class="space-y-1">
            <RouterLink :to="{ name: 'trash' }" class="w-full flex items-center gap-3.5 px-3 py-2.5 text-sm text-[var(--text-secondary)] rounded-xl transition-all duration-200 hover:bg-[var(--bg-input)] hover:text-[var(--text-main)] no-underline">
              <i class="fa-solid fa-trash w-5 text-center flex-shrink-0 text-lg"></i>
              <span>휴지통</span>
            </RouterLink>
            <RouterLink
              :to="{ name: 'storage' }"
              class="w-full flex items-center gap-3.5 px-3 py-2.5 text-sm text-[var(--text-secondary)] rounded-xl transition-all duration-200 hover:bg-[var(--bg-input)] hover:text-[var(--text-main)] no-underline"
              active-class="current-location"
            >
              <i class="fa-solid fa-cloud w-5 text-center flex-shrink-0 text-lg"></i>
              <span>저장용량</span>
            </RouterLink>
            <RouterLink
              v-if="isAdministrator"
              :to="{ name: 'administrator' }"
              class="w-full flex items-center gap-3.5 px-3 py-2.5 text-sm text-[var(--text-secondary)] rounded-xl transition-all duration-200 hover:bg-[var(--bg-input)] hover:text-[var(--text-main)] no-underline"
              active-class="current-location"
            >
              <i class="fa-solid fa-user-shield w-5 text-center flex-shrink-0 text-lg"></i>
              <span>관리자 페이지</span>
            </RouterLink>
          </div>
        </nav>
      </div>
    </aside>

    <button
      aria-controls="workspace-navigation" @click="toggleSidebar"
      type="button"
      class="sidebar-toggle absolute top-4 z-50 flex h-9 w-9 items-center justify-center rounded-xl border border-[var(--border-color)] bg-[var(--bg-elevated)] text-[var(--text-main)] hover:bg-[var(--bg-input)]"
      :title="isSidebarOpen ? '사이드바 숨기기' : '사이드바 보이기'"
      :aria-label="isSidebarOpen ? '사이드바 숨기기' : '사이드바 보이기'"
      :aria-expanded="isSidebarOpen"
    >
      <svg width="19" height="19" viewBox="0 0 20 20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path :d="isSidebarOpen ? 'm12 5-5 5 5 5' : 'M3 5h14M3 10h14M3 15h14'"/></svg>
    </button>
  </div>
</template>

<style scoped>
/* Scrollbar Styling */
nav::-webkit-scrollbar {
  width: 6px;
}

nav::-webkit-scrollbar-track {
  background: transparent;
}

nav::-webkit-scrollbar-thumb {
  background: var(--border-color);
  border-radius: 3px;
}

nav::-webkit-scrollbar-thumb:hover {
  background: var(--text-muted);
}
/* The wrapper reserves space. The menu keeps its width while sliding out. */
.work-nav {
  --menu-width: 16rem;
  flex: none;
  width: 0;
  transition: width var(--panel-duration) var(--panel-ease);
}
.work-nav.expanded { width: var(--menu-width) }
#workspace-navigation {
  position: absolute;
  inset: 0 0 0 auto;
  width: var(--menu-width);
  background: linear-gradient(175deg, var(--sky), var(--bg-sidebar) 280px);
  transition: visibility var(--panel-duration);
}
.work-nav:not(.expanded) #workspace-navigation { visibility: hidden }
.workspace-brand { align-self:center; padding:17px 20px }
.workspace-brand .sidebar-mascot { width:80px; height:48px }
.work-nav nav a { min-height:44px; font-size:15px; font-weight:550; padding:10px 15px; margin:3px 0; border-radius:13px }
.work-nav nav a:hover {background:var(--bg-main)}
.work-nav nav .current-location { background:var(--bg-main); color:var(--accent); font-weight:720; box-shadow:var(--shadow-sm) }
.work-nav nav .create-workspace {
  display:grid;
  place-items:center;
  padding:4px;
  min-width:32px;
  min-height:32px;
  margin-block:0;
  color:var(--text-muted);
  transition:background-color .15s ease;
}
.work-nav nav .create-workspace:hover {color:var(--accent)}
.work-nav nav i {font-size:16px}
.work-nav nav .section-chevron {font-size:12px;color:var(--text-muted)}
.nav-note {font-size:13px; word-break:keep-all; line-height:1.6; color:var(--text-muted); padding:8px 12px}
.sidebar-toggle {
  left: 12px;
  top: 18px;
  border-radius: 50%;
  color: var(--text-secondary);
  transition: left var(--panel-duration) var(--panel-ease), background-color .18s;
}
.expanded .sidebar-toggle { left: calc(var(--menu-width) - 21px) }
.sidebar-toggle:hover { color: var(--accent) }
@media (max-width:940px) {
  .work-nav {position:fixed;left:0;top:0;height:100dvh;z-index:310;pointer-events:none}
  .work-nav :is(aside,.sidebar-toggle) {pointer-events:auto}
  .nav-curtain {
    position:fixed;
    inset:0;
    background:var(--bg-overlay);
    pointer-events:none;
    opacity:0;
    visibility:hidden;
    transition:opacity var(--panel-duration) var(--panel-ease), visibility var(--panel-duration);
  }
  .expanded .nav-curtain {pointer-events:auto;opacity:1;visibility:visible}
}
@media(max-width:720px) { .sidebar-toggle { top:12px } }
</style>
