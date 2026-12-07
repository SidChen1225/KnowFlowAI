import { onBeforeUnmount, onMounted, type Ref } from 'vue'
import * as echarts from 'echarts'
import type { EChartsOption, EChartsType } from 'echarts'

export function useECharts(container: Ref<HTMLElement | null>) {
  let chart: EChartsType | null = null
  let observer: ResizeObserver | null = null

  function init(): void {
    if (!container.value || chart) return
    chart = echarts.init(container.value, undefined, { renderer: 'canvas' })
    observer = new ResizeObserver(() => chart?.resize())
    observer.observe(container.value)
  }

  function render(option: EChartsOption): void {
    init()
    chart?.setOption(option, true)
    chart?.resize()
  }

  function resize(): void {
    chart?.resize()
  }

  function dispose(): void {
    observer?.disconnect()
    observer = null
    chart?.dispose()
    chart = null
  }

  onMounted(init)
  onBeforeUnmount(dispose)

  return { init, render, resize, dispose }
}
