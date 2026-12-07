<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppHeader from '@/components/AppHeader.vue'
import EmptyState from '@/components/EmptyState.vue'
import { getOrders } from '@/api/reward'
import type { RewardOrder, RewardOrderStatus } from '@/types'
import { formatDate, formatPoints } from '@/utils/format'

const router = useRouter()

const orders = ref<RewardOrder[]>([])
const page = ref(1)
const loadingMore = ref(false)
const finished = ref(false)
const initialLoading = ref(true)

const STATUS_META: Record<
  RewardOrderStatus,
  { label: string; color: string; background: string }
> = {
  PENDING: { label: '待发货', color: '#B45309', background: '#FEF4E6' },
  SHIPPED: { label: '已发货', color: '#2563EB', background: '#EAF2FE' },
  COMPLETED: { label: '已完成', color: '#15803D', background: '#E9F9EF' },
  CANCELLED: { label: '已取消', color: '#6B8089', background: '#F1F5F6' }
}

function statusMeta(status: RewardOrderStatus) {
  return STATUS_META[status] ?? { label: status, color: '#6B8089', background: '#F1F5F6' }
}

async function fetchPage(reset = false): Promise<void> {
  if (reset) {
    page.value = 1
    finished.value = false
    orders.value = []
    initialLoading.value = true
  }
  if (finished.value && !reset) {
    loadingMore.value = false
    return
  }

  loadingMore.value = true
  const targetPage = page.value
  try {
    const result = await getOrders({ page: targetPage, size: 10 })
    if (targetPage === 1) orders.value = result.records
    else orders.value.push(...result.records)
    finished.value =
      result.records.length === 0 || targetPage >= Math.max(result.pages, 1)
    page.value = targetPage + 1
  } catch {
    if (targetPage === 1) orders.value = []
    finished.value = true
  } finally {
    loadingMore.value = false
    initialLoading.value = false
  }
}

function goMall(): void {
  void router.push('/reward/mall')
}

onMounted(() => {
  void fetchPage(true)
})
</script>

<template>
  <div class="page page--no-tab orders-page">
    <AppHeader title="我的订单" back>
      <template #right>
        <button type="button" @click="goMall">去商城</button>
      </template>
    </AppHeader>

    <div class="orders-body">
      <div v-if="initialLoading" class="skeleton-list">
        <div v-for="index in 3" :key="index" class="skeleton-card gp-card">
          <van-skeleton :row="3" />
        </div>
      </div>

      <template v-else>
        <van-list
          v-model:loading="loadingMore"
          :finished="finished"
          :immediate-check="false"
          :finished-text="orders.length ? '没有更多了' : ''"
          @load="fetchPage(false)"
        >
          <article v-for="order in orders" :key="order.id" class="order-card gp-card">
            <div class="order-head">
              <span class="order-no">订单号 {{ order.orderNo }}</span>
              <span
                class="order-status"
                :style="{
                  color: statusMeta(order.status).color,
                  background: statusMeta(order.status).background
                }"
              >
                {{ statusMeta(order.status).label }}
              </span>
            </div>

            <div class="order-item">
              <span class="order-thumb">
                <img v-if="order.itemImage" :src="order.itemImage" alt="" />
                <van-icon v-else name="gift-o" size="22" />
              </span>
              <div class="order-info">
                <h3 class="order-name">{{ order.itemName }}</h3>
                <p class="order-qty">x{{ order.quantity }}</p>
              </div>
              <span class="order-cost num">
                {{ formatPoints(order.pointsCost) }}
                <em>积分</em>
              </span>
            </div>

            <div class="order-foot">
              <span>{{ formatDate(order.createdAt, 'M月D日 HH:mm') }}</span>
              <span v-if="order.receiver">收货人：{{ order.receiver }}</span>
            </div>
          </article>
        </van-list>

        <div v-if="!orders.length" class="gp-card empty-card">
          <EmptyState
            icon="logistics"
            title="还没有兑换订单"
            description="用积分兑换一份健康好物，给控糖生活一点奖励"
            action-text="去逛逛"
            @action="goMall"
          />
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped lang="scss">
.orders-body {
  padding: 12px 16px calc(24px + env(safe-area-inset-bottom, 0px));
}

.skeleton-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.skeleton-card {
  padding: 16px;
}

.order-card {
  margin-bottom: 10px;
  padding: 14px 15px 12px;
}

.order-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-bottom: 10px;
  border-bottom: 1px solid #f4f8f8;
}

.order-no {
  overflow: hidden;
  color: #9aafb7;
  font-size: 9px;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.order-status {
  flex-shrink: 0;
  padding: 3px 8px;
  border-radius: 999px;
  font-size: 9px;
  font-weight: 600;
}

.order-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 11px 0 10px;
}

.order-thumb {
  display: grid;
  place-items: center;
  flex-shrink: 0;
  width: 52px;
  height: 52px;
  overflow: hidden;
  border-radius: 12px;
  color: #12a596;
  background: linear-gradient(135deg, #e3f9f5, #cbf1eb);

  img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
}

.order-info {
  flex: 1;
  min-width: 0;
}

.order-name {
  overflow: hidden;
  color: #16323a;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
  text-overflow: ellipsis;
}

.order-qty {
  margin-top: 3px;
  color: #9aafb7;
  font-size: 10px;
}

.order-cost {
  flex-shrink: 0;
  color: #0e9e91;
  font-size: 15px;
  font-weight: 600;

  em {
    color: #9aafb7;
    font-size: 8px;
    font-style: normal;
    font-weight: 400;
  }
}

.order-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-top: 9px;
  border-top: 1px solid #f4f8f8;
  color: #b2c3c9;
  font-size: 9px;
}

.empty-card {
  margin-top: 6px;
}
</style>
