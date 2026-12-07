<script setup lang="ts">
import { computed, onActivated, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from 'vant'
import AppHeader from '@/components/AppHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import { getPosts, getTopics, likePost } from '@/api/community'
import type { CommunityPost, TopicStat } from '@/types'
import { formatNumber, formatRelative } from '@/utils/format'

const router = useRouter()

const fallbackTopics = ['饮食', '运动', '用药', '心理', '经验分享']

const topics = ref<TopicStat[]>([])
const activeTopic = ref('全部')
const sort = ref<'latest' | 'hot'>('latest')
const posts = ref<CommunityPost[]>([])
const page = ref(1)
const loadingMore = ref(false)
const finished = ref(false)
const initialLoading = ref(true)
const pulseId = ref<number | null>(null)
let loadedOnce = false

const topicChips = computed(() => {
  const source = topics.value.length
    ? topics.value
    : fallbackTopics.map((name) => ({ name, count: 0 }))
  return [{ name: '全部', count: 0 }, ...source]
})

const isEmpty = computed(() => !initialLoading.value && posts.value.length === 0)

async function loadTopics(): Promise<void> {
  try {
    topics.value = await getTopics()
  } catch {
    topics.value = []
  }
}

async function fetchPage(reset = false): Promise<void> {
  if (reset) {
    page.value = 1
    finished.value = false
    posts.value = []
    initialLoading.value = true
  }
  if (finished.value && !reset) {
    loadingMore.value = false
    return
  }

  loadingMore.value = true
  const targetPage = page.value
  try {
    const result = await getPosts({
      page: targetPage,
      size: 10,
      sort: sort.value,
      topic: activeTopic.value === '全部' ? undefined : activeTopic.value
    })
    if (targetPage === 1) posts.value = result.records
    else posts.value.push(...result.records)
    finished.value =
      result.records.length === 0 || targetPage >= Math.max(result.pages, 1)
    page.value = targetPage + 1
  } catch {
    if (targetPage === 1) posts.value = []
    finished.value = true
  } finally {
    loadingMore.value = false
    initialLoading.value = false
  }
}

async function toggleLike(post: CommunityPost): Promise<void> {
  const previousLiked = post.liked
  const previousCount = post.likeCount
  post.liked = !previousLiked
  post.likeCount = Math.max(previousCount + (post.liked ? 1 : -1), 0)
  pulseId.value = post.id
  window.setTimeout(() => {
    if (pulseId.value === post.id) pulseId.value = null
  }, 460)

  try {
    const result = await likePost(post.id)
    post.liked = result.liked
    post.likeCount = result.likeCount
  } catch {
    post.liked = previousLiked
    post.likeCount = previousCount
    showToast({ message: '操作失败，请稍后重试', position: 'bottom' })
  }
}

function openPost(id: number): void {
  void router.push(`/community/${id}`)
}

function goCreate(): void {
  void router.push('/community/create')
}

function authorInitial(name: string): string {
  return name.trim().slice(0, 1) || '糖'
}

watch([activeTopic, sort], () => {
  void fetchPage(true)
})

onMounted(async () => {
  await Promise.allSettled([loadTopics(), fetchPage(true)])
  loadedOnce = true
})

onActivated(() => {
  if (loadedOnce) {
    void loadTopics()
    void fetchPage(true)
  }
})
</script>

<template>
  <div class="page community-page">
    <AppHeader title="糖友社区">
      <template #right>
        <button type="button" @click="goCreate">发帖</button>
      </template>
    </AppHeader>

    <div class="topic-bar">
      <div class="topic-chips hide-scrollbar">
        <button
          v-for="topic in topicChips"
          :key="topic.name"
          class="topic-chip"
          :class="{ 'is-active': activeTopic === topic.name }"
          type="button"
          @click="activeTopic = topic.name"
        >
          {{ topic.name }}
          <span v-if="topic.count">{{ topic.count }}</span>
        </button>
      </div>
    </div>

    <div class="community-body">
      <div class="feed-head">
        <div>
          <h2 class="feed-title">糖友动态</h2>
          <p class="feed-sub">一起控糖，不孤单</p>
        </div>
        <div class="sort-switch">
          <button
            type="button"
            :class="{ 'is-active': sort === 'latest' }"
            @click="sort = 'latest'"
          >
            最新
          </button>
          <button type="button" :class="{ 'is-active': sort === 'hot' }" @click="sort = 'hot'">
            热门
          </button>
        </div>
      </div>

      <div v-if="initialLoading" class="skeleton-list">
        <div v-for="index in 3" :key="index" class="skeleton-card gp-card">
          <van-skeleton avatar :row="3" />
        </div>
      </div>

      <template v-else>
        <van-list
          v-model:loading="loadingMore"
          :finished="finished"
          :immediate-check="false"
          :finished-text="posts.length ? '没有更多了' : ''"
          @load="fetchPage(false)"
        >
          <article
            v-for="post in posts"
            :key="post.id"
            class="post-card gp-card"
            @click="openPost(post.id)"
          >
            <div class="post-author">
              <span class="gp-avatar post-avatar">
                <img v-if="post.author.avatar" :src="post.author.avatar" alt="" />
                <span v-else>{{ authorInitial(post.author.nickname) }}</span>
              </span>
              <div class="post-author__info">
                <span class="post-author__name">{{ post.author.nickname }}</span>
                <span class="post-author__time">{{ formatRelative(post.createdAt) }}</span>
              </div>
              <span class="post-topic">#{{ post.topic }}</span>
            </div>

            <h3 class="post-title">{{ post.title }}</h3>
            <p class="post-excerpt">{{ post.content }}</p>

            <div
              v-if="post.images?.length"
              class="post-images"
              :class="`post-images--${Math.min(post.images.length, 9)}`"
            >
              <div
                v-for="(image, index) in post.images.slice(0, 9)"
                :key="index"
                class="post-image"
              >
                <img v-if="image" :src="image" alt="" loading="lazy" />
                <span v-else class="post-image__placeholder gp-shimmer">
                  <van-icon name="photo-o" size="18" />
                </span>
              </div>
            </div>

            <div class="post-footer">
              <button
                class="post-action"
                :class="{ 'is-liked': post.liked, 'is-popping': pulseId === post.id }"
                type="button"
                @click.stop="toggleLike(post)"
              >
                <van-icon :name="post.liked ? 'like' : 'like-o'" size="16" />
                <span>{{ formatNumber(post.likeCount) }}</span>
              </button>
              <span class="post-action post-action--static">
                <van-icon name="comment-o" size="16" />
                <span>{{ formatNumber(post.commentCount) }}</span>
              </span>
              <span v-if="post.viewCount" class="post-views">
                <van-icon name="eye-o" size="14" />
                {{ formatNumber(post.viewCount) }}
              </span>
            </div>
          </article>
        </van-list>

        <div v-if="isEmpty" class="gp-card empty-card">
          <EmptyState
            icon="friends-o"
            title="还没有动态"
            :description="activeTopic === '全部' ? '成为第一个分享控糖故事的人吧' : '这个话题下还没有帖子'"
            action-text="发布动态"
            @action="goCreate"
          />
        </div>
      </template>
    </div>

    <button class="fab" type="button" aria-label="发布动态" @click="goCreate">
      <van-icon name="plus" size="22" />
    </button>
  </div>
</template>

<style scoped lang="scss">
.community-page {
  position: relative;
}

.topic-bar {
  position: sticky;
  top: 56px;
  z-index: 20;
  padding: 10px 16px 8px;
  background: rgba(244, 247, 249, 0.93);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
}

.topic-chips {
  display: flex;
  gap: 7px;
  overflow-x: auto;
}

.topic-chip {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  flex-shrink: 0;
  height: 30px;
  padding: 0 13px;
  border: 1px solid #e7eef0;
  border-radius: 999px;
  color: #6b8089;
  background: #fff;
  font-size: 11px;
  transition:
    color 0.18s ease,
    background 0.18s ease,
    border-color 0.18s ease;

  span {
    color: #b2c3c9;
    font-size: 9px;
  }

  &.is-active {
    border-color: transparent;
    color: #fff;
    background: linear-gradient(135deg, #12b5a5, #38d9c0);
    box-shadow: 0 4px 12px rgba(18, 181, 165, 0.22);
    font-weight: 600;

    span {
      color: rgba(255, 255, 255, 0.72);
    }
  }
}

.community-body {
  padding: 6px 16px 10px;
}

.feed-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin: 2px 2px 10px;
}

.feed-title {
  color: #16323a;
  font-size: 16px;
  font-weight: 600;
}

.feed-sub {
  margin-top: 2px;
  color: #b2c3c9;
  font-size: 9px;
}

.sort-switch {
  display: flex;
  gap: 2px;
  padding: 2px;
  border-radius: 999px;
  background: #e9f1f1;

  button {
    height: 24px;
    padding: 0 10px;
    border: none;
    border-radius: 999px;
    color: #8aa0a8;
    background: transparent;
    font-size: 10px;
    transition:
      color 0.18s ease,
      background 0.18s ease;

    &.is-active {
      color: #0e9e91;
      background: #fff;
      box-shadow: 0 2px 6px rgba(12, 74, 74, 0.06);
      font-weight: 600;
    }
  }
}

.skeleton-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.skeleton-card {
  padding: 16px;
}

.post-card {
  margin-bottom: 10px;
  padding: 14px 15px 10px;
  transition: transform 0.18s ease;

  &:active {
    transform: scale(0.99);
  }
}

.post-author {
  display: flex;
  align-items: center;
  gap: 9px;
}

.post-avatar {
  width: 36px;
  height: 36px;
  font-size: 13px;
}

.post-author__info {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.post-author__name {
  overflow: hidden;
  color: #16323a;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.post-author__time {
  color: #b2c3c9;
  font-size: 9px;
}

.post-topic {
  flex-shrink: 0;
  padding: 3px 8px;
  border-radius: 999px;
  color: #0e9e91;
  background: #e7f8f5;
  font-size: 9px;
}

.post-title {
  margin-top: 10px;
  color: #16323a;
  font-size: 15px;
  font-weight: 600;
  line-height: 1.45;
}

.post-excerpt {
  display: -webkit-box;
  margin-top: 4px;
  overflow: hidden;
  color: #6b8089;
  font-size: 12px;
  line-height: 1.65;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
}

.post-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 4px;
  margin-top: 9px;

  &--1 {
    grid-template-columns: minmax(0, 72%);
  }

  &--2 {
    grid-template-columns: repeat(2, 1fr);
  }
}

.post-image {
  position: relative;
  aspect-ratio: 1;
  overflow: hidden;
  border-radius: 8px;
  background: #eef4f4;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
}

.post-image__placeholder {
  display: grid;
  place-items: center;
  width: 100%;
  height: 100%;
  color: #b2c3c9;
}

.post-footer {
  display: flex;
  align-items: center;
  gap: 18px;
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px solid #f4f8f8;
}

.post-action {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 0;
  border: none;
  color: #8aa0a8;
  background: transparent;
  font-size: 10px;
  transition: color 0.18s ease;

  &.is-liked {
    color: #ef4444;
  }

  &.is-popping :deep(.van-icon) {
    animation: like-pop 0.45s cubic-bezier(0.34, 1.56, 0.64, 1);
  }

  &--static {
    color: #8aa0a8;
  }
}

.post-views {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  margin-left: auto;
  color: #b2c3c9;
  font-size: 9px;
}

@keyframes like-pop {
  0% {
    transform: scale(1);
  }
  40% {
    transform: scale(1.35);
  }
  70% {
    transform: scale(0.92);
  }
  100% {
    transform: scale(1);
  }
}

.empty-card {
  margin-top: 6px;
}

.fab {
  position: fixed;
  right: max(16px, calc((100vw - 480px) / 2 + 16px));
  bottom: calc(var(--gp-tabbar-height) + 24px + env(safe-area-inset-bottom, 0px));
  z-index: 20;
  display: grid;
  place-items: center;
  width: 52px;
  height: 52px;
  padding: 0;
  border: none;
  border-radius: 50%;
  color: #fff;
  background: linear-gradient(135deg, #12b5a5, #38d9c0);
  box-shadow: 0 10px 24px rgba(18, 181, 165, 0.38);
  transition: transform 0.18s ease;

  &:active {
    transform: scale(0.92);
  }
}
</style>
