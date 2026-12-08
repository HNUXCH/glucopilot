<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showSuccessToast, showToast } from 'vant'
import type { UploaderFileListItem } from 'vant'
import AppHeader from '@/components/AppHeader.vue'
import { createPost, getTopics } from '@/api/community'
import { uploadImage } from '@/api/file'
import type { TopicStat } from '@/types'

const router = useRouter()

const fallbackTopics = ['饮食', '运动', '用药', '心理', '经验分享']

const title = ref('')
const content = ref('')
const topic = ref('')
const topics = ref<TopicStat[]>([])
const submitting = ref(false)
const uploading = ref(false)

/** 已上传成功的图片（v-model 交给 van-uploader 维护，类型用它自带的） */
const files = ref<UploaderFileListItem[]>([])
const imageUrls = computed(() =>
  files.value.map((item) => item.url).filter((url): url is string => Boolean(url))
)

const topicOptions = computed(() =>
  topics.value.length ? topics.value.map((item) => item.name) : fallbackTopics
)

const canSubmit = computed(
  () =>
    title.value.trim().length >= 2 &&
    content.value.trim().length >= 10 &&
    Boolean(topic.value) &&
    !submitting.value
)

async function loadTopics(): Promise<void> {
  try {
    topics.value = await getTopics()
  } catch {
    topics.value = []
  }
  if (!topic.value && topicOptions.value.length) {
    topic.value = topicOptions.value[0]
  }
}

/**
 * 选图后立即上传，拿到服务端地址再提交帖子。
 * 之所以不把文件塞进发帖请求：图片体积大、失败要单独重试，
 * 和「发一条文字帖」是两种失败语义，分开处理前端才好做局部重试。
 */
async function afterRead(item: UploaderFileListItem | UploaderFileListItem[]): Promise<void> {
  const list = Array.isArray(item) ? item : [item]
  uploading.value = true
  try {
    for (const entry of list) {
      if (!entry.file) continue
      try {
        entry.status = 'uploading'
        entry.url = await uploadImage(entry.file)
        entry.status = 'done'
      } catch (error) {
        entry.status = 'failed'
        entry.message = '上传失败，请重试'
      }
    }
  } finally {
    uploading.value = false
  }
}

async function submit(): Promise<void> {
  if (title.value.trim().length < 2) {
    showToast({ message: '标题至少 2 个字', position: 'bottom' })
    return
  }
  if (content.value.trim().length < 10) {
    showToast({ message: '正文至少 10 个字', position: 'bottom' })
    return
  }
  if (!topic.value) {
    showToast({ message: '请选择一个话题', position: 'bottom' })
    return
  }
  if (submitting.value) return

  submitting.value = true
  try {
    const result = await createPost({
      title: title.value.trim(),
      content: content.value.trim(),
      topic: topic.value,
      images: imageUrls.value
    })

    if (result.status === 'PENDING') {
      showToast({
        message: '已提交，AI 审核中',
        icon: 'underway-o',
        duration: 2400
      })
    } else {
      showSuccessToast('发布成功')
    }

    const state = window.history.state as { back?: string | null } | null
    if (state?.back) router.back()
    else void router.replace('/community')
  } catch {
    showToast({ message: '发布失败，请稍后重试', position: 'bottom' })
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  void loadTopics()
})
</script>

<template>
  <div class="page page--no-tab post-create-page">
    <AppHeader title="发布动态" back />

    <div class="create-body">
      <section class="form-card gp-card">
        <van-field
          v-model="title"
          maxlength="40"
          show-word-limit
          placeholder="给动态起个标题"
          class="title-field"
        />
        <div class="form-divider" />
        <van-field
          v-model="content"
          type="textarea"
          :rows="7"
          maxlength="500"
          show-word-limit
          placeholder="分享你的控糖经验、饮食心得，或者此刻的心情…"
          class="content-field"
        />
      </section>

      <section class="section">
        <div class="section-head">
          <h2 class="section-title">添加图片</h2>
          <span class="section-sub">最多 9 张 · JPG/PNG · 5MB 内</span>
        </div>
        <van-uploader
          v-model="files"
          :max-count="9"
          :max-size="5 * 1024 * 1024"
          accept="image/jpeg,image/png"
          multiple
          :after-read="afterRead"
          @oversize="showToast({ message: '单张图片不能超过 5MB', position: 'bottom' })"
        />
      </section>

      <section class="section">
        <div class="section-head">
          <h2 class="section-title">选择话题</h2>
          <span class="section-sub">让更多糖友看到</span>
        </div>
        <div class="topic-grid">
          <button
            v-for="item in topicOptions"
            :key="item"
            class="topic-chip"
            :class="{ 'is-active': topic === item }"
            type="button"
            @click="topic = item"
          >
            #{{ item }}
          </button>
        </div>
      </section>

      <div class="create-tip">
        <span class="create-tip__icon">
          <van-icon name="shield-o" size="15" />
        </span>
        <p>发布后 AI 会自动审核内容，请友善交流、分享真实经验，不发布医疗诊断或广告信息。</p>
      </div>

      <div class="submit-bar">
        <van-button
          block
          round
          type="primary"
          :loading="submitting"
          :disabled="!canSubmit"
          @click="submit"
        >
          发布
        </van-button>
        <p class="submit-tip">优质内容有机会获得积分奖励</p>
      </div>
    </div>
  </div>
</template>

<style scoped lang="scss">
.create-body {
  padding: 14px 16px calc(24px + env(safe-area-inset-bottom, 0px));
}

.form-card {
  padding: 4px 16px;
}

.title-field {
  padding: 12px 0;

  :deep(.van-field__control) {
    color: #16323a;
    font-size: 18px;
    font-weight: 600;
    line-height: 1.5;
  }

  :deep(.van-field__word-limit) {
    font-size: 10px;
  }
}

.form-divider {
  height: 1px;
  background: #f1f5f6;
}

.content-field {
  padding: 12px 0 14px;

  :deep(.van-field__control) {
    color: #4d666f;
    font-size: 14px;
    line-height: 1.8;
  }

  :deep(.van-field__word-limit) {
    font-size: 10px;
  }
}

.topic-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.topic-chip {
  height: 34px;
  padding: 0 14px;
  border: 1px solid #e7eef0;
  border-radius: 999px;
  color: #6b8089;
  background: #fff;
  font-size: 11px;
  transition:
    color 0.18s ease,
    background 0.18s ease,
    border-color 0.18s ease,
    transform 0.16s ease;

  &:active {
    transform: scale(0.95);
  }

  &.is-active {
    border-color: transparent;
    color: #fff;
    background: linear-gradient(135deg, #12b5a5, #38d9c0);
    box-shadow: 0 5px 12px rgba(18, 181, 165, 0.22);
    font-weight: 600;
  }
}

.create-tip {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-top: 18px;
  padding: 11px 12px;
  border-radius: 12px;
  color: #8a6d3b;
  background: #fffaf0;

  p {
    font-size: 10px;
    line-height: 1.65;
  }
}

.create-tip__icon {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 22px;
  height: 22px;
  margin-top: 1px;
  border-radius: 7px;
  color: #d9930a;
  background: #fff1d6;
}

.submit-bar {
  margin-top: 22px;
}

.submit-tip {
  margin-top: 10px;
  color: #b2c3c9;
  font-size: 10px;
  text-align: center;
}
</style>
