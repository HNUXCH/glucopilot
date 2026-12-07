<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { showDialog, showToast } from 'vant'
import AppHeader from '@/components/AppHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import { exchangeItem, getMall, getPoints } from '@/api/reward'
import { usePatientStore } from '@/stores/patient'
import type { MallItem } from '@/types'
import { formatPoints } from '@/utils/format'

const router = useRouter()
const patient = usePatientStore()

const items = ref<MallItem[]>([])
const balance = ref(0)
const loading = ref(true)
const loadFailed = ref(false)
const showExchange = ref(false)
const selected = ref<MallItem | null>(null)
const quantity = ref(1)
const receiver = ref('')
const phone = ref('')
const address = ref('')
const submitting = ref(false)

const maxQuantity = computed(() => {
  if (!selected.value) return 1
  const affordable = Math.floor(balance.value / Math.max(selected.value.pointsCost, 1))
  return Math.max(Math.min(selected.value.stock, affordable), 1)
})

const totalPoints = computed(() =>
  selected.value ? selected.value.pointsCost * quantity.value : 0
)

const phoneValid = computed(() => /^1[3-9]\d{9}$/.test(phone.value.trim()))

const canSubmit = computed(
  () =>
    Boolean(selected.value) &&
    receiver.value.trim().length >= 2 &&
    phoneValid.value &&
    address.value.trim().length >= 5 &&
    quantity.value >= 1 &&
    quantity.value <= maxQuantity.value &&
    balance.value >= totalPoints.value &&
    !submitting.value
)

function coverTone(index: number): string {
  const tones = ['mint', 'blue', 'amber', 'pink']
  return tones[index % tones.length]
}

async function loadData(): Promise<void> {
  loading.value = true
  loadFailed.value = false
  const results = await Promise.allSettled([
    patient.loadProfile(),
    getMall(),
    getPoints({ page: 1, size: 5 })
  ])

  const [profileResult, mallResult, pointsResult] = results
  if (mallResult.status === 'fulfilled') items.value = mallResult.value

  if (pointsResult.status === 'fulfilled') {
    balance.value = pointsResult.value.balance
    patient.setPoints(pointsResult.value.balance)
  } else if (profileResult.status === 'fulfilled') {
    balance.value = patient.pointsBalance
  }

  loadFailed.value = results.every((item) => item.status === 'rejected')
  loading.value = false
}

function openExchange(item: MallItem): void {
  if (item.stock <= 0) {
    showToast({ message: '该商品已兑完', position: 'bottom' })
    return
  }
  if (balance.value < item.pointsCost) {
    showToast({ message: '积分不足，继续记录血糖赚积分吧', position: 'bottom' })
    return
  }
  selected.value = item
  quantity.value = 1
  showExchange.value = true
}

function changeQuantity(delta: number): void {
  const next = quantity.value + delta
  if (next < 1 || next > maxQuantity.value) return
  quantity.value = next
}

async function submitExchange(): Promise<void> {
  if (!selected.value) return
  if (!receiver.value.trim()) {
    showToast({ message: '请填写收货人', position: 'bottom' })
    return
  }
  if (!phoneValid.value) {
    showToast({ message: '请填写正确的手机号', position: 'bottom' })
    return
  }
  if (address.value.trim().length < 5) {
    showToast({ message: '请填写详细收货地址', position: 'bottom' })
    return
  }
  if (!canSubmit.value) return

  submitting.value = true
  try {
    const result = await exchangeItem(selected.value.id, {
      quantity: quantity.value,
      receiver: receiver.value.trim(),
      phone: phone.value.trim(),
      address: address.value.trim()
    })
    balance.value = result.balanceAfter
    patient.setPoints(result.balanceAfter)
    showExchange.value = false
    showDialog({
      title: '兑换成功',
      message: `订单号：${result.orderNo}\n已扣除 ${formatPoints(result.pointsCost)} 积分，剩余 ${formatPoints(
        result.balanceAfter
      )} 积分`,
      confirmButtonText: '知道了'
    }).catch(() => undefined)
    await loadData()
  } catch {
    showToast({ message: '兑换失败，请稍后重试', position: 'bottom' })
  } finally {
    submitting.value = false
  }
}

function goOrders(): void {
  void router.push('/reward/orders')
}

onMounted(() => {
  void loadData()
})
</script>

<template>
  <div class="page page--no-tab mall-page">
    <AppHeader title="积分商城" back>
      <template #right>
        <button type="button" @click="goOrders">我的订单</button>
      </template>
    </AppHeader>

    <div class="mall-body">
      <section class="balance-card">
        <span class="balance-card__glow balance-card__glow--one" />
        <span class="balance-card__glow balance-card__glow--two" />
        <div class="balance-card__top">
          <div>
            <p class="balance-card__label">我的积分</p>
            <p class="balance-card__value num">
              {{ formatPoints(balance) }}
              <span>积分</span>
            </p>
          </div>
          <span class="balance-card__icon">
            <van-icon name="diamond-o" size="24" />
          </span>
        </div>
        <div class="balance-card__foot">
          <span>记录血糖、发布优质内容都可赚积分</span>
          <button type="button" @click="goOrders">查看订单</button>
        </div>
      </section>

      <div class="section-head mall-head">
        <h2 class="section-title">健康好物</h2>
        <span class="section-sub">积分当钱花</span>
      </div>

      <div v-if="loading" class="goods-grid">
        <div v-for="index in 4" :key="index" class="goods-skeleton gp-card">
          <div class="goods-skeleton__cover gp-shimmer" />
          <van-skeleton :row="2" />
        </div>
      </div>

      <template v-else>
        <div v-if="loadFailed && !items.length" class="gp-card">
          <EmptyState
            icon="warning-o"
            title="商城加载失败"
            description="请稍后重试，或下拉刷新页面"
            action-text="重新加载"
            @action="loadData"
          />
        </div>

        <div v-else-if="items.length" class="goods-grid">
          <article
            v-for="(item, index) in items"
            :key="item.id"
            class="goods-card gp-card"
            :class="{ 'is-soldout': item.stock <= 0 }"
          >
            <div class="goods-cover" :class="`goods-cover--${coverTone(index)}`">
              <img v-if="item.image" :src="item.image" :alt="item.name" loading="lazy" />
              <span v-else class="goods-cover__placeholder">
                <van-icon name="gift-o" size="30" />
              </span>
              <span class="goods-stock">{{ item.stock > 0 ? `库存 ${item.stock}` : '已兑完' }}</span>
            </div>
            <div class="goods-info">
              <h3 class="goods-name">{{ item.name }}</h3>
              <p class="goods-desc">{{ item.description || '精选健康好物' }}</p>
              <div class="goods-foot">
                <span class="goods-cost num">
                  {{ formatPoints(item.pointsCost) }}
                  <em>积分</em>
                </span>
                <button
                  class="goods-btn"
                  type="button"
                  :disabled="item.stock <= 0 || balance < item.pointsCost"
                  @click="openExchange(item)"
                >
                  {{ item.stock <= 0 ? '已兑完' : balance < item.pointsCost ? '积分不足' : '兑换' }}
                </button>
              </div>
            </div>
          </article>
        </div>

        <div v-else class="gp-card">
          <EmptyState
            icon="gift-o"
            title="暂无可兑换商品"
            description="先去记录血糖攒积分，好物马上就来"
            action-text="去记录"
            @action="router.push('/records/create')"
          />
        </div>
      </template>

      <p class="mall-footer">积分兑换规则以商城页面展示为准</p>
    </div>

    <van-popup v-model:show="showExchange" position="bottom" round>
      <div v-if="selected" class="exchange">
        <div class="exchange__head">
          <div>
            <p class="exchange__kicker">兑换确认</p>
            <h3 class="exchange__title">{{ selected.name }}</h3>
          </div>
          <button class="exchange__close" type="button" @click="showExchange = false">
            <van-icon name="cross" size="16" />
          </button>
        </div>

        <div class="exchange__item">
          <span class="exchange__thumb" :class="`goods-cover--${coverTone(items.indexOf(selected))}`">
            <img v-if="selected.image" :src="selected.image" alt="" />
            <van-icon v-else name="gift-o" size="22" />
          </span>
          <div class="exchange__item-info">
            <span>{{ formatPoints(selected.pointsCost) }} 积分 / 件</span>
            <em>库存 {{ selected.stock }} 件</em>
          </div>
          <div class="stepper">
            <button type="button" :disabled="quantity <= 1" @click="changeQuantity(-1)">−</button>
            <span class="num">{{ quantity }}</span>
            <button
              type="button"
              :disabled="quantity >= maxQuantity"
              @click="changeQuantity(1)"
            >
              +
            </button>
          </div>
        </div>

        <div class="exchange__total">
          <span>合计积分</span>
          <strong class="num">{{ formatPoints(totalPoints) }}</strong>
          <em>余额 {{ formatPoints(balance) }}</em>
        </div>

        <div class="exchange__form">
          <van-field v-model="receiver" label="收货人" maxlength="20" placeholder="请输入姓名" />
          <van-field
            v-model="phone"
            label="手机号"
            type="tel"
            maxlength="11"
            placeholder="请输入手机号"
          />
          <van-field
            v-model="address"
            label="收货地址"
            type="textarea"
            :rows="2"
            maxlength="100"
            placeholder="省市区 + 详细地址"
          />
        </div>

        <van-button
          block
          round
          type="primary"
          class="exchange__submit"
          :loading="submitting"
          :disabled="!canSubmit"
          @click="submitExchange"
        >
          确认兑换
        </van-button>
        <p class="exchange__tip">积分兑换后不可退回，请确认收货信息准确</p>
      </div>
    </van-popup>
  </div>
</template>

<style scoped lang="scss">
.mall-body {
  padding: 12px 16px calc(24px + env(safe-area-inset-bottom, 0px));
}

.balance-card {
  position: relative;
  padding: 18px 16px 14px;
  overflow: hidden;
  border-radius: 20px;
  color: #fff;
  background: linear-gradient(120deg, #0e9e92 0%, #12b5a5 50%, #38d9c0 100%);
  box-shadow: 0 12px 28px rgba(18, 181, 165, 0.28);
}

.balance-card__glow {
  position: absolute;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(255, 255, 255, 0.2), transparent 70%);

  &--one {
    top: -56px;
    right: -30px;
    width: 150px;
    height: 150px;
  }

  &--two {
    bottom: -70px;
    left: -30px;
    width: 130px;
    height: 130px;
    opacity: 0.7;
  }
}

.balance-card__top {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
}

.balance-card__label {
  color: rgba(255, 255, 255, 0.78);
  font-size: 11px;
  letter-spacing: 0.3px;
}

.balance-card__value {
  margin-top: 5px;
  font-size: 38px;
  font-weight: 600;
  line-height: 1;
  letter-spacing: -1px;

  span {
    margin-left: 4px;
    color: rgba(255, 255, 255, 0.72);
    font-size: 11px;
    font-weight: 400;
    letter-spacing: 0.2px;
  }
}

.balance-card__icon {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  border: 1px solid rgba(255, 255, 255, 0.28);
  border-radius: 14px;
  color: #fff;
  background: rgba(255, 255, 255, 0.16);
  backdrop-filter: blur(8px);
}

.balance-card__foot {
  position: relative;
  z-index: 1;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-top: 16px;
  padding-top: 11px;
  border-top: 1px solid rgba(255, 255, 255, 0.16);
  color: rgba(255, 255, 255, 0.72);
  font-size: 9px;

  button {
    flex-shrink: 0;
    padding: 0;
    border: none;
    color: #fff;
    background: transparent;
    font-size: 9px;
    text-decoration: underline;
    text-underline-offset: 2px;
  }
}

.mall-head {
  margin: 20px 2px 10px;
}

.goods-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
}

.goods-skeleton {
  padding: 8px;
  overflow: hidden;

  &__cover {
    height: 104px;
    margin-bottom: 10px;
    border-radius: 12px;
  }
}

.goods-card {
  overflow: hidden;
  transition:
    transform 0.18s ease,
    opacity 0.18s ease;

  &:active {
    transform: scale(0.985);
  }

  &.is-soldout {
    opacity: 0.72;
  }
}

.goods-cover {
  position: relative;
  display: grid;
  place-items: center;
  height: 108px;
  overflow: hidden;

  &--mint {
    background: linear-gradient(135deg, #e3f9f5, #cbf1eb);
    color: #12a596;
  }

  &--blue {
    background: linear-gradient(135deg, #eef4ff, #dfeaff);
    color: #3b82f6;
  }

  &--amber {
    background: linear-gradient(135deg, #fff7e8, #ffeed0);
    color: #d9930a;
  }

  &--pink {
    background: linear-gradient(135deg, #fff0f4, #ffe2ea);
    color: #ec6c8d;
  }

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
}

.goods-cover__placeholder {
  display: grid;
  place-items: center;
  width: 64px;
  height: 64px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.55);
  backdrop-filter: blur(4px);
}

.goods-stock {
  position: absolute;
  top: 8px;
  left: 8px;
  padding: 2px 7px;
  border-radius: 999px;
  color: #6b8089;
  background: rgba(255, 255, 255, 0.82);
  font-size: 8px;
}

.goods-info {
  padding: 9px 10px 10px;
}

.goods-name {
  display: -webkit-box;
  overflow: hidden;
  color: #16323a;
  font-size: 12px;
  font-weight: 600;
  line-height: 1.45;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
}

.goods-desc {
  margin-top: 3px;
  overflow: hidden;
  color: #b2c3c9;
  font-size: 9px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.goods-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
  margin-top: 8px;
}

.goods-cost {
  color: #0e9e91;
  font-size: 16px;
  font-weight: 600;
  white-space: nowrap;

  em {
    color: #9aafb7;
    font-size: 8px;
    font-style: normal;
    font-weight: 400;
  }
}

.goods-btn {
  flex-shrink: 0;
  height: 26px;
  padding: 0 10px;
  border: none;
  border-radius: 999px;
  color: #fff;
  background: linear-gradient(135deg, #12b5a5, #38d9c0);
  font-size: 9px;
  font-weight: 600;

  &:disabled {
    color: #b2c3c9;
    background: #edf3f4;
  }
}

.mall-footer {
  margin: 18px 0 2px;
  color: #b2c3c9;
  font-size: 9px;
  text-align: center;
}

.exchange {
  max-height: 88vh;
  padding: 18px 18px calc(16px + env(safe-area-inset-bottom, 0px));
  overflow-y: auto;
}

.exchange__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.exchange__kicker {
  color: #9aafb7;
  font-size: 10px;
}

.exchange__title {
  margin-top: 2px;
  color: #16323a;
  font-size: 17px;
  font-weight: 600;
}

.exchange__close {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: none;
  border-radius: 50%;
  color: #9aafb7;
  background: #f4f8f8;
}

.exchange__item {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 14px;
  padding: 10px;
  border-radius: 13px;
  background: #f7fbfb;
}

.exchange__thumb {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 46px;
  height: 46px;
  overflow: hidden;
  border-radius: 10px;

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
}

.exchange__item-info {
  display: flex;
  flex: 1;
  flex-direction: column;
  gap: 2px;
  min-width: 0;

  span {
    color: #4d666f;
    font-size: 11px;
    font-weight: 500;
  }

  em {
    color: #b2c3c9;
    font-size: 9px;
    font-style: normal;
  }
}

.stepper {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;

  button {
    display: grid;
    place-items: center;
    width: 24px;
    height: 24px;
    padding: 0;
    border: 1px solid #e7eef0;
    border-radius: 7px;
    color: #4d666f;
    background: #fff;
    font-size: 14px;
    line-height: 1;

    &:disabled {
      color: #d5e0e2;
      background: #f4f8f8;
    }
  }

  span {
    min-width: 16px;
    color: #16323a;
    font-size: 13px;
    font-weight: 600;
    text-align: center;
  }
}

.exchange__total {
  display: flex;
  align-items: baseline;
  gap: 5px;
  margin-top: 14px;

  span {
    color: #6b8089;
    font-size: 11px;
  }

  strong {
    color: #0e9e91;
    font-size: 22px;
    font-weight: 600;
  }

  em {
    margin-left: auto;
    color: #9aafb7;
    font-size: 9px;
    font-style: normal;
  }
}

.exchange__form {
  margin-top: 12px;
  padding: 2px 12px;
  border: 1px solid #edf3f4;
  border-radius: 13px;

  :deep(.van-field) {
    padding: 11px 0;
  }

  :deep(.van-field__label) {
    width: 58px;
    font-size: 12px;
  }

  :deep(.van-field__control) {
    font-size: 12px;
  }
}

.exchange__submit {
  margin-top: 16px;
}

.exchange__tip {
  margin-top: 9px;
  color: #b2c3c9;
  font-size: 9px;
  text-align: center;
}
</style>
