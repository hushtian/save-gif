import { convertStatus, parseCompress } from "@/lib/convert"
import { SaveError } from "@/lib/save-error"
import { parseXStatus } from "@/lib/x-url"

const hits = new Map<string, number[]>()
let active = 0

export async function POST(request: Request) {
  const site = request.headers.get("sec-fetch-site")
  if (site && site !== "same-origin" && site !== "none") {
    return jsonError("这个请求被拒绝了。", 403)
  }

  const length = Number(request.headers.get("content-length") || "0")
  if (Number.isFinite(length) && length > 8_000) {
    return jsonError("链接太长了。", 400)
  }

  const caller = clientKey(request)
  if (limited(caller)) {
    return jsonError("点得太勤了，等一分钟再保存。", 429)
  }
  if (active >= 2) {
    return jsonError("正在转别的 GIF，请过几秒再试。", 429)
  }

  let body: unknown
  try {
    body = await request.json()
  } catch {
    return jsonError("请粘贴 X 帖子链接。", 400)
  }
  const record = body && typeof body === "object" ? body : {}
  const url = "url" in record && typeof record.url === "string" ? record.url : ""
  const compress = parseCompress("compress" in record ? record.compress : undefined)
  if (!url.trim()) return jsonError("请粘贴 X 帖子链接。", 400)
  if (url.length > 2_000) return jsonError("链接太长了。", 400)

  const status = parseXStatus(url)
  if (!status) {
    return jsonError("这不是 X 的帖子链接。请复制 x.com 里那条 GIF 的链接。", 400)
  }

  active += 1
  try {
    const result = await convertStatus(status, compress)
    const meta = Buffer.from(JSON.stringify(result.meta)).toString("base64")
    return new Response(new Uint8Array(result.bytes), {
      status: 200,
      headers: {
        "content-type": result.contentType,
        "cache-control": "no-store",
        "x-save-meta": meta,
        "content-disposition": `inline; filename="${result.meta.filename}"`,
      },
    })
  } catch (error) {
    if (error instanceof SaveError) return jsonError(error.message, error.status)
    console.error("convert failed")
    return jsonError("转换失败了，过一会儿再试。", 500)
  } finally {
    active -= 1
  }
}

function jsonError(message: string, status: number) {
  return Response.json({ error: message }, { status, headers: { "cache-control": "no-store" } })
}

function clientKey(request: Request) {
  const forwarded = request.headers.get("x-forwarded-for")?.split(",")[0]?.trim()
  return forwarded || request.headers.get("x-real-ip") || "local"
}

function limited(key: string) {
  const now = Date.now()
  const recent = (hits.get(key) ?? []).filter((time) => now - time < 60_000)
  if (recent.length >= 12) {
    hits.set(key, recent)
    return true
  }
  recent.push(now)
  hits.set(key, recent)
  if (hits.size > 500) {
    const oldest = hits.keys().next().value
    if (oldest) hits.delete(oldest)
  }
  return false
}
