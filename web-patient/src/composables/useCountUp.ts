import { onBeforeUnmount, ref, toValue, watch, type MaybeRefOrGetter } from 'vue'

export interface CountUpOptions {
  duration?: number
  decimals?: number
}

/** 数字滚动动画，用于血糖值 / 健康评分等核心指标 */
export function useCountUp(
  source: MaybeRefOrGetter<number | null | undefined>,
  options: CountUpOptions = {}
) {
  const duration = options.duration ?? 900
  const decimals = options.decimals ?? 0
  const display = ref(0)

  let frame = 0
  let startedAt = 0
  let from = 0
  let to = 0

  function tick(now: number): void {
    const progress = duration <= 0 ? 1 : Math.min((now - startedAt) / duration, 1)
    const eased = 1 - Math.pow(1 - progress, 3)
    display.value = Number((from + (to - from) * eased).toFixed(decimals))
    if (progress < 1) {
      frame = requestAnimationFrame(tick)
    }
  }

  function animate(target: number): void {
    cancelAnimationFrame(frame)
    from = display.value
    to = target
    startedAt = performance.now()
    frame = requestAnimationFrame(tick)
  }

  watch(
    () => toValue(source),
    (value) => {
      if (value === null || value === undefined || !Number.isFinite(value)) {
        cancelAnimationFrame(frame)
        display.value = 0
        return
      }
      animate(value)
    },
    { immediate: true }
  )

  onBeforeUnmount(() => {
    cancelAnimationFrame(frame)
  })

  return display
}
