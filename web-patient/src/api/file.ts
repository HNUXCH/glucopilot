import service from './http'

/** 上传接口返回体（拦截器已把 { code, data } 拆成 data）。 */
export interface UploadResult {
  url: string
  size: number
}

/**
 * 上传一张图片，返回可直接放进 `<img src>` 的地址。
 *
 * <p>为什么单独放在这里：multipart 的 `Content-Type` 必须由浏览器自动补上 boundary，
 * 复用全局实例的默认 `application/json` 会让后端解析失败。</p>
 */
export async function uploadImage(file: File): Promise<string> {
  const form = new FormData()
  form.append('file', file)

  const payload = (await service.request({
    url: '/files',
    method: 'POST',
    data: form,
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 30000
  })) as unknown as UploadResult

  return payload.url
}
