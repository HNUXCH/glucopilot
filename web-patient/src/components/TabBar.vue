<script setup lang="ts">
// 底部导航：中间为凸起的 AI 入口
</script>

<template>
  <van-tabbar
    route
    :border="false"
    active-color="#12B5A5"
    inactive-color="#8AA0A8"
    safe-area-inset-bottom
    class="gp-tabbar"
  >
    <!--
      注意：首页必须用「路由名」而不是 to="/"。
      Vant 判断 tab 是否激活时会用 to 去匹配 $route.matched 里的**所有层级**，
      而首页是布局路由 `/` 的子路由——`to="/"` 与父级记录的 path 相同，
      导致在任何 tab 页上都判定为"已激活"，onClick 里的 if(!active) 直接跳过，点不动。
      用 { name: 'home' } 后只会在真正处于首页时匹配到子路由记录。
    -->
    <van-tabbar-item :to="{ name: 'home' }" icon="wap-home-o">首页</van-tabbar-item>
    <van-tabbar-item to="/records" icon="notes-o">记录</van-tabbar-item>
    <van-tabbar-item to="/ai" class="tabbar-ai">
      <template #icon>
        <span class="ai-fab">
          <svg viewBox="0 0 24 24" width="24" height="24" fill="none" aria-hidden="true">
            <path
              d="M12 3.3c-4.8 0-8.7 3.45-8.7 7.7 0 2.32 1.16 4.4 3 5.8l-.62 3.34 3.6-1.73c.85.2 1.76.3 2.72.3 4.8 0 8.7-3.45 8.7-7.7S16.8 3.3 12 3.3Z"
              stroke="currentColor"
              stroke-width="1.7"
              stroke-linejoin="round"
            />
            <path
              d="M8.3 11h.01M12 11h.01M15.7 11h.01"
              stroke="currentColor"
              stroke-width="2.3"
              stroke-linecap="round"
            />
          </svg>
          <i class="ai-fab__spark" />
        </span>
      </template>
      糖糖AI
    </van-tabbar-item>
    <van-tabbar-item to="/community" icon="friends-o">社区</van-tabbar-item>
    <van-tabbar-item to="/me" icon="user-o">我的</van-tabbar-item>
  </van-tabbar>
</template>

<style scoped lang="scss">
.tabbar-ai {
  position: relative;
  overflow: visible;
}

.tabbar-ai :deep(.van-tabbar-item__icon) {
  height: 0;
  margin-bottom: 0;
  overflow: visible;
}

.tabbar-ai :deep(.van-tabbar-item__text) {
  margin-top: 24px;
  font-size: 10px;
  line-height: 1.2;
}

.ai-fab {
  position: absolute;
  top: -26px;
  left: 50%;
  display: grid;
  place-items: center;
  width: 54px;
  height: 54px;
  border: 4px solid #fff;
  border-radius: 50%;
  color: #fff;
  background: linear-gradient(135deg, #12b5a5, #38d9c0);
  box-shadow: 0 8px 20px rgba(18, 181, 165, 0.42);
  transform: translateX(-50%);
  transition:
    transform 0.22s cubic-bezier(0.34, 1.56, 0.64, 1),
    box-shadow 0.22s ease;
}

.ai-fab__spark {
  position: absolute;
  top: 9px;
  right: 9px;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #fff;
  opacity: 0.9;
  box-shadow: 0 0 6px rgba(255, 255, 255, 0.9);
}

.tabbar-ai.van-tabbar-item--active .ai-fab {
  transform: translateX(-50%) translateY(-2px) scale(1.04);
  box-shadow: 0 10px 24px rgba(18, 181, 165, 0.5);
}
</style>
