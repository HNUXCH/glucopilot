import { onBeforeUnmount, onMounted, shallowRef, watch, type Ref } from 'vue'
import type { EChartsType } from 'echarts/core'
import { echarts, type EChartsOption } from '@/utils/chart'

/**
 * ECharts 生命周期管理：init / setOption / resize / dispose
 * 容器尺寸变化通过 ResizeObserver 监听，避免移动端旋转或布局变化后图表模糊。
 */
export function useChart(
  container: Ref<HTMLElement | null>,
  option: Readonly<Ref<EChartsOption>>
) {
  const chart = shallowRef<EChartsType | null>(null)
  let observer: ResizeObserver | null = null
  let raf = 0

  function resize(): void {
    chart.value?.resize()
  }

  function init(): void {
    const el = container.value
    if (!el || chart.value) return
    // 容器隐藏（v-show / keep-alive）时尺寸为 0，等待可见后由视图再次调用 init
    if (el.clientWidth === 0 || el.clientHeight === 0) return
    chart.value = echarts.init(el, undefined, { renderer: 'canvas' })
    chart.value.setOption(option.value, true)
    if (typeof ResizeObserver !== 'undefined') {
      observer = new ResizeObserver(() => resize())
      observer.observe(el)
    }
  }

  onMounted(() => {
    raf = requestAnimationFrame(() => {
      init()
      resize()
    })
    window.addEventListener('resize', resize)
  })

  watch(
    option,
    (value) => {
      if (!chart.value) {
        init()
        return
      }
      chart.value.setOption(value, true)
    },
    { deep: true }
  )

  onBeforeUnmount(() => {
    cancelAnimationFrame(raf)
    window.removeEventListener('resize', resize)
    observer?.disconnect()
    observer = null
    chart.value?.dispose()
    chart.value = null
  })

  return { chart, resize, init }
}
