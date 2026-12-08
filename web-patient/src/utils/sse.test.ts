import { test } from 'node:test'
import assert from 'node:assert/strict'
import { parseSseBlock, splitSseBuffer } from './sse.ts'

test('parseSseBlock：普通帧解析出事件名与 data', () => {
  const frame = parseSseBlock('event: delta\ndata: {"text":"你好"}')
  assert.deepEqual(frame, { event: 'delta', data: '{"text":"你好"}' })
})

test('parseSseBlock：缺省 event 时按 message 处理', () => {
  const frame = parseSseBlock('data: hello')
  assert.equal(frame?.event, 'message')
  assert.equal(frame?.data, 'hello')
})

test('parseSseBlock：多行 data 按换行拼接', () => {
  const frame = parseSseBlock('event: delta\ndata: line1\ndata: line2')
  assert.equal(frame?.data, 'line1\nline2')
})

test('parseSseBlock：只有注释的心跳帧返回 null', () => {
  assert.equal(parseSseBlock(': ping'), null)
  assert.equal(parseSseBlock(''), null)
})

test('parseSseBlock：冒号后仅去掉一个空格，其余保留', () => {
  const frame = parseSseBlock('data:  two spaces')
  assert.equal(frame?.data, ' two spaces')
})

test('parseSseBlock：值里含冒号时只按第一个冒号切分', () => {
  const frame = parseSseBlock('data: {"url":"http://a/b"}')
  assert.equal(frame?.data, '{"url":"http://a/b"}')
})

test('splitSseBuffer：一次切出多帧并保留不完整尾部', () => {
  const { blocks, rest } = splitSseBuffer('event: a\ndata: 1\n\nevent: b\ndata: 2\n\nevent: c\nda')
  assert.equal(blocks.length, 2)
  assert.equal(blocks[0], 'event: a\ndata: 1')
  assert.equal(blocks[1], 'event: b\ndata: 2')
  assert.equal(rest, 'event: c\nda')
})

test('splitSseBuffer：CRLF 归一化后同样能切分', () => {
  const { blocks, rest } = splitSseBuffer('event: a\r\ndata: 1\r\n\r\n')
  assert.deepEqual(blocks, ['event: a\ndata: 1'])
  assert.equal(rest, '')
})

test('splitSseBuffer：没有完整帧时原样留在 rest 里', () => {
  const { blocks, rest } = splitSseBuffer('event: a\ndata: 1')
  assert.equal(blocks.length, 0)
  assert.equal(rest, 'event: a\ndata: 1')
})
