import { test } from 'node:test'
import assert from 'node:assert/strict'
import {
  clampValue,
  gaugeProgress,
  isGlucoseLevel,
  readingLevel,
  resolveLevel,
  scoreLevelFromValue,
  tirProgress,
  toMgdl,
  toMmol
} from './glucose.ts'

test('resolveLevel：按目标区间分级', () => {
  assert.equal(resolveLevel(3.0), 'LOW')
  assert.equal(resolveLevel(5.6), 'IN_RANGE')
  assert.equal(resolveLevel(12.0), 'HIGH')
  assert.equal(resolveLevel(15.0), 'VERY_HIGH')
})

test('resolveLevel：边界值归属', () => {
  // 目标下界/上界本身算达标
  assert.equal(resolveLevel(3.9), 'IN_RANGE')
  assert.equal(resolveLevel(10.0), 'IN_RANGE')
  // 13.9 是 VERY_HIGH 的门槛，恰好等于时仍算 HIGH
  assert.equal(resolveLevel(13.9), 'HIGH')
  assert.equal(resolveLevel(13.95), 'VERY_HIGH')
})

test('resolveLevel：支持自定义目标区间', () => {
  assert.equal(resolveLevel(6.5, 6.0, 6.0), 'HIGH')
  assert.equal(resolveLevel(5.8, 6.0, 6.0), 'LOW')
})

test('resolveLevel：非法数值兜底为达标，避免整页渲染崩掉', () => {
  assert.equal(resolveLevel(Number.NaN), 'IN_RANGE')
  assert.equal(resolveLevel(Number.POSITIVE_INFINITY), 'IN_RANGE')
})

test('readingLevel：后端已给等级时优先采用', () => {
  assert.equal(readingLevel({ value: 5.0, level: 'HIGH' }), 'HIGH')
  // 后端等级非法时回退到本地计算
  assert.equal(readingLevel({ value: 5.0, level: 'UNKNOWN' as never }), 'IN_RANGE')
})

test('isGlucoseLevel：只认四个枚举值', () => {
  assert.equal(isGlucoseLevel('LOW'), true)
  assert.equal(isGlucoseLevel('IN_RANGE'), true)
  assert.equal(isGlucoseLevel('NORMAL'), false)
  assert.equal(isGlucoseLevel(''), false)
})

test('scoreLevelFromValue：四档阈值', () => {
  assert.equal(scoreLevelFromValue(95), 'EXCELLENT')
  assert.equal(scoreLevelFromValue(85), 'EXCELLENT')
  assert.equal(scoreLevelFromValue(84), 'GOOD')
  assert.equal(scoreLevelFromValue(70), 'GOOD')
  assert.equal(scoreLevelFromValue(69), 'FAIR')
  assert.equal(scoreLevelFromValue(55), 'FAIR')
  assert.equal(scoreLevelFromValue(54), 'POOR')
})

test('toMgdl / toMmol：往返换算误差可接受', () => {
  assert.equal(toMgdl(5.6), 101)
  assert.equal(toMmol(101), 5.6)
  assert.equal(toMmol(180), 10)
  // 单向舍入，允许 0.1 的往返偏差
  for (const mmol of [3.9, 5.5, 7.2, 9.8, 13.9]) {
    assert.ok(Math.abs(toMmol(toMgdl(mmol)) - mmol) <= 0.1)
  }
})

test('tirProgress：空值与越界都被夹到 0~1', () => {
  assert.equal(tirProgress(null), 0)
  assert.equal(tirProgress(undefined), 0)
  assert.equal(tirProgress(Number.NaN), 0)
  assert.equal(tirProgress(-0.2), 0)
  assert.equal(tirProgress(1.4), 1)
  assert.equal(tirProgress(0.68), 0.68)
})

test('gaugeProgress：映射到 2~18 并保留视觉余量', () => {
  // 极低值也给一点弧长，不至于看起来像"完全没有"
  assert.ok(gaugeProgress(2) >= 0.02)
  assert.ok(gaugeProgress(18) <= 0.98)
  assert.equal(gaugeProgress(null), 0)
  assert.ok(Math.abs(gaugeProgress(10) - 0.5) < 1e-9)
})

test('clampValue：上下界收敛', () => {
  assert.equal(clampValue(5, 1, 10), 5)
  assert.equal(clampValue(-3, 1, 10), 1)
  assert.equal(clampValue(99, 1, 10), 10)
})
