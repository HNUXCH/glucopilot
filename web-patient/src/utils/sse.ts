/**
 * SSE 帧解析（纯函数，无副作用）。
 *
 * 抽出来的原因：这段逻辑是"服务端怎么切块、怎么分帧"的全部约定，
 * 一旦写错表现为"偶发丢字/断流"，在浏览器里极难复现。
 * 做成纯函数后可以直接用 `node --test` 覆盖各种切法。
 */

/** 一帧：事件名 + 原始 data 文本 */
export interface SseEvent {
  event: string
  data: string
}

/**
 * 解析单个 SSE 帧（不含分隔用的空行）。
 *
 * 规则按 SSE 规范：
 * - `event:` 指定事件名，缺省为 `message`
 * - `data:` 可以出现多次，按换行拼接
 * - 以 `:` 开头的是注释行，忽略
 * - 值前若有一个空格会被去掉（`data: {"a":1}`）
 *
 * @returns 没有 data 行时返回 null（例如只有注释的心跳帧）
 */
export function parseSseBlock(block: string): SseEvent | null {
  let event = 'message'
  const dataLines: string[] = []

  for (const rawLine of block.split('\n')) {
    if (!rawLine || rawLine.startsWith(':')) continue
    const colon = rawLine.indexOf(':')
    const field = colon === -1 ? rawLine : rawLine.slice(0, colon)
    let value = colon === -1 ? '' : rawLine.slice(colon + 1)
    if (value.startsWith(' ')) value = value.slice(1)

    if (field === 'event') {
      event = value.trim()
    } else if (field === 'data') {
      dataLines.push(value)
    }
  }

  if (dataLines.length === 0) return null
  return { event, data: dataLines.join('\n') }
}

/**
 * 从缓冲区里切出所有完整帧，返回剩余的不完整尾部。
 *
 * 网络分片可能在任意位置断开（甚至把一个 UTF-8 字符切成两半），
 * 所以必须把"没遇到 `\n\n`"的部分留到下次拼接，不能直接解析。
 */
export function splitSseBuffer(buffer: string): { blocks: string[]; rest: string } {
  const normalized = buffer.replace(/\r\n/g, '\n')
  const blocks: string[] = []
  let rest = normalized

  for (;;) {
    const boundary = rest.indexOf('\n\n')
    if (boundary === -1) break
    blocks.push(rest.slice(0, boundary))
    rest = rest.slice(boundary + 2)
  }

  return { blocks, rest }
}
