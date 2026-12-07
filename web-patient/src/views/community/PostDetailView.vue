<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { showImagePreview, showSuccessToast, showToast } from 'vant'
import AppHeader from '@/components/AppHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import { createComment, getComments, getPost, likePost } from '@/api/community'
import type { CommunityComment, CommunityPost } from '@/types'
import { formatNumber, formatRelative, formatTime } from '@/utils/format'

const props = defineProps<{ id: string }>()

const post = ref<CommunityPost | null>(null)
const comments = ref<CommunityComment[]>([])
const loading = ref(true)
const failed = ref(false)
const commentText = ref('')
const submitting = ref(false)
const likePulse = ref(false)

const postId = computed(() => Number(props.id))

const paragraphs = computed(() =>
  post.value ? post.value.content.split(/\n+/).filter((item) => item.trim()) : []
)

const images = computed(() => post.value?.images ?? [])

function authorInitial(name: string | undefined): string {
  return (name ?? '糖').trim().slice(0, 1) || '糖'
}

async function loadData(): Promise<void> {
  loading.value = true
  failed.value = false
  try {
    const postData = await getPost(postId.value)
    post.value = postData
    try {
      const commentsData = await getComments(postId.value, 1, 50)
      comments.value = commentsData.records
    } catch {
      // 评论接口异常不影响正文展示
      comments.value = []
    }
  } catch {
    failed.value = true
  } finally {
    loading.value = false
  }
}

async function toggleLike(): Promise<void> {
  const data = post.value
  if (!data) return
  const previousLiked = data.liked
  const previousCount = data.likeCount
  data.liked = !previousLiked
  data.likeCount = Math.max(previousCount + (data.liked ? 1 : -1), 0)
  likePulse.value = true
  window.setTimeout(() => {
    likePulse.value = false
  }, 450)

  try {
    const result = await likePost(data.id)
    data.liked = result.liked
    data.likeCount = result.likeCount
  } catch {
    data.liked = previousLiked
    data.likeCount = previousCount
    showToast({ message: '操作失败，请稍后重试', position: 'bottom' })
  }
}

function previewImage(index: number): void {
  if (!images.value.length) return
  showImagePreview({ images: images.value, startPosition: index })
}

async function sendComment(): Promise<void> {
  const content = commentText.value.trim()
  if (!content) {
    showToast({ message: '说点什么再发送吧', position: 'bottom' })
    return
  }
  if (!post.value || submitting.value) return

  submitting.value = true
  try {
    const created = await createComment(postId.value, { content })
    comments.value = [created, ...comments.value]
    post.value.commentCount += 1
    commentText.value = ''
    showSuccessToast('评论成功')
  } catch {
    showToast({ message: '评论失败，请稍后重试', position: 'bottom' })
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  void loadData()
})
</script>

<template>
  <div class="page page--no-tab post-detail-page">
    <AppHeader title="帖子详情" back />

    <div v-if="loading" class="detail-body">
      <div class="skeleton-card gp-card">
        <van-skeleton title avatar :row="6" />
      </div>
    </div>

    <div v-else-if="failed || !post" class="detail-body">
      <div class="gp-card">
        <EmptyState
          icon="warning-o"
          title="帖子加载失败"
          description="内容可能已被删除，或网络暂时不可用"
          action-text="重新加载"
          @action="loadData"
        />
      </div>
    </div>

    <div v-else class="detail-body">
      <article class="post gp-card">
        <div class="post-head">
          <span class="gp-avatar post-avatar">
            <img v-if="post.author.avatar" :src="post.author.avatar" alt="" />
            <span v-else>{{ authorInitial(post.author.nickname) }}</span>
          </span>
          <div class="post-author">
            <span class="post-author__name">{{ post.author.nickname }}</span>
            <span class="post-author__meta">
              {{ formatRelative(post.createdAt) }} · {{ post.topic }}
            </span>
          </div>
          <span class="post-topic">#{{ post.topic }}</span>
        </div>

        <h1 class="post-title">{{ post.title }}</h1>

        <div class="post-content">
          <p v-for="(paragraph, index) in paragraphs" :key="index">{{ paragraph }}</p>
        </div>

        <div
          v-if="images.length"
          class="post-images"
          :class="`post-images--${Math.min(images.length, 9)}`"
        >
          <button
            v-for="(image, index) in images.slice(0, 9)"
            :key="index"
            class="post-image"
            type="button"
            @click="previewImage(index)"
          >
            <img v-if="image" :src="image" alt="" loading="lazy" />
            <span v-else class="post-image__placeholder gp-shimmer">
              <van-icon name="photo-o" size="20" />
            </span>
          </button>
        </div>

        <div class="post-footer">
          <button
            class="post-action"
            :class="{ 'is-liked': post.liked, 'is-popping': likePulse }"
            type="button"
            @click="toggleLike"
          >
            <van-icon :name="post.liked ? 'like' : 'like-o'" size="18" />
            <span>{{ formatNumber(post.likeCount) }}</span>
          </button>
          <span class="post-action post-action--static">
            <van-icon name="comment-o" size="18" />
            <span>{{ formatNumber(post.commentCount) }}</span>
          </span>
          <span v-if="post.viewCount" class="post-views">
            <van-icon name="eye-o" size="14" />
            {{ formatNumber(post.viewCount) }} 次浏览
          </span>
        </div>
      </article>

      <section class="comments gp-card">
        <div class="comments__head">
          <h2 class="comments__title">评论</h2>
          <span class="comments__count">{{ comments.length }}</span>
        </div>

        <div v-if="comments.length" class="comments__list">
          <article v-for="comment in comments" :key="comment.id" class="comment">
            <span class="gp-avatar comment__avatar">
              <img v-if="comment.author.avatar" :src="comment.author.avatar" alt="" />
              <span v-else>{{ authorInitial(comment.author.nickname) }}</span>
            </span>
            <div class="comment__body">
              <div class="comment__head">
                <span class="comment__name">{{ comment.author.nickname }}</span>
                <span class="comment__time">{{ formatTime(comment.createdAt) }}</span>
              </div>
              <p class="comment__content">{{ comment.content }}</p>
            </div>
          </article>
        </div>

        <EmptyState
          v-else
          icon="comment-o"
          title="还没有评论"
          description="说点什么，给糖友一点鼓励吧"
          tone="neutral"
        />
      </section>

      <p class="detail-footer">友善交流，分享经验，不构成医疗建议</p>
    </div>

    <div v-if="post" class="comment-bar">
      <div class="comment-bar__input">
        <input
          v-model="commentText"
          type="text"
          maxlength="200"
          placeholder="说点什么…"
          @keydown.enter.prevent="sendComment"
        />
      </div>
      <button
        class="comment-bar__send"
        type="button"
        :disabled="!commentText.trim() || submitting"
        @click="sendComment"
      >
        {{ submitting ? '发送中' : '发送' }}
      </button>
    </div>
  </div>
</template>

<style scoped lang="scss">
.post-detail-page {
  padding-bottom: calc(84px + env(safe-area-inset-bottom, 0px));
}

.detail-body {
  padding: 12px 16px 12px;
}

.skeleton-card {
  padding: 18px;
}

.post {
  padding: 16px;
}

.post-head {
  display: flex;
  align-items: center;
  gap: 9px;
}

.post-avatar {
  width: 38px;
  height: 38px;
  font-size: 13px;
}

.post-author {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.post-author__name {
  color: #16323a;
  font-size: 12px;
  font-weight: 600;
}

.post-author__meta {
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
  margin-top: 13px;
  color: #16323a;
  font-size: 20px;
  font-weight: 600;
  line-height: 1.45;
  letter-spacing: 0.2px;
}

.post-content {
  margin-top: 9px;

  p {
    color: #4d666f;
    font-size: 14px;
    line-height: 1.85;
    white-space: pre-wrap;
    word-break: break-word;

    & + p {
      margin-top: 8px;
    }
  }
}

.post-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 5px;
  margin-top: 12px;

  &--1 {
    grid-template-columns: minmax(0, 78%);
  }

  &--2 {
    grid-template-columns: repeat(2, 1fr);
  }
}

.post-image {
  position: relative;
  aspect-ratio: 1;
  padding: 0;
  overflow: hidden;
  border: none;
  border-radius: 10px;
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
  gap: 20px;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid #f1f5f6;
}

.post-action {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 0;
  border: none;
  color: #8aa0a8;
  background: transparent;
  font-size: 11px;

  &.is-liked {
    color: #ef4444;
  }

  &.is-popping :deep(.van-icon) {
    animation: detail-like 0.45s cubic-bezier(0.34, 1.56, 0.64, 1);
  }

  &--static {
    color: #8aa0a8;
  }
}

@keyframes detail-like {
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

.post-views {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  margin-left: auto;
  color: #b2c3c9;
  font-size: 9px;
}

.comments {
  margin-top: 12px;
  padding: 16px;
}

.comments__head {
  display: flex;
  align-items: center;
  gap: 6px;
  padding-bottom: 4px;
}

.comments__title {
  color: #16323a;
  font-size: 15px;
  font-weight: 600;
}

.comments__count {
  display: grid;
  place-items: center;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 999px;
  color: #0e9e91;
  background: #e7f8f5;
  font-size: 9px;
  font-weight: 600;
}

.comments__list {
  margin-top: 4px;
}

.comment {
  display: flex;
  gap: 9px;
  padding: 12px 0;

  & + & {
    border-top: 1px solid #f4f8f8;
  }
}

.comment__avatar {
  width: 32px;
  height: 32px;
  font-size: 11px;
}

.comment__body {
  flex: 1;
  min-width: 0;
}

.comment__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.comment__name {
  color: #4d666f;
  font-size: 11px;
  font-weight: 600;
}

.comment__time {
  color: #b2c3c9;
  font-size: 9px;
}

.comment__content {
  margin-top: 3px;
  color: #4d666f;
  font-size: 12px;
  line-height: 1.65;
  word-break: break-word;
}

.detail-footer {
  margin: 16px 0 4px;
  color: #b2c3c9;
  font-size: 9px;
  text-align: center;
}

.comment-bar {
  position: fixed;
  right: 0;
  bottom: 0;
  left: 0;
  z-index: 30;
  display: flex;
  align-items: center;
  gap: 9px;
  max-width: 480px;
  margin: 0 auto;
  padding: 9px 14px calc(9px + env(safe-area-inset-bottom, 0px));
  background: rgba(255, 255, 255, 0.97);
  border-top: 1px solid #edf2f3;
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
}

.comment-bar__input {
  flex: 1;
  padding: 0 13px;
  border-radius: 999px;
  background: #f4f8f8;

  input {
    width: 100%;
    height: 38px;
    padding: 0;
    border: none;
    outline: none;
    color: #16323a;
    background: transparent;
    font-size: 13px;

    &::placeholder {
      color: #b2c3c9;
    }
  }
}

.comment-bar__send {
  flex-shrink: 0;
  height: 38px;
  padding: 0 16px;
  border: none;
  border-radius: 999px;
  color: #fff;
  background: linear-gradient(135deg, #12b5a5, #38d9c0);
  font-size: 12px;
  font-weight: 600;
  transition: opacity 0.18s ease;

  &:disabled {
    color: #b2c3c9;
    background: #edf3f4;
  }
}
</style>
