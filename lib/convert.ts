import { execFile } from "node:child_process"
import { access, mkdtemp, readFile, rm, writeFile } from "node:fs/promises"
import { tmpdir } from "node:os"
import { join } from "node:path"
import { promisify } from "node:util"
import ffmpegStatic from "ffmpeg-static"
import { SaveError } from "@/lib/save-error"
import type { ParsedStatus } from "@/lib/x-url"

const exec = promisify(execFile)

const MAX_MEDIA_BYTES = 25 * 1024 * 1024
const MAX_GIF_BYTES = 8 * 1024 * 1024
const MAX_SECONDS = 20

const MEDIA_HOSTS = new Set(["video.twimg.com", "pbs.twimg.com"])

export const COMPRESS_LEVELS = ["clear", "medium", "small"] as const
export type CompressLevel = (typeof COMPRESS_LEVELS)[number]

export function parseCompress(value: unknown): CompressLevel {
  if (value === "medium" || value === "small") return value
  return "clear"
}

export type SaveMeta = {
  kind: "gif" | "video" | "photo"
  filename: string
  bytes: number
  seconds: number
  screenName: string | null
  compress: CompressLevel
}

type RemoteMedia = {
  kind: "gif" | "video" | "photo"
  url: string
}

const PRESETS: Record<CompressLevel, { fps: number; width: number; colors: number; bayer: number }> = {
  clear: { fps: 10, width: 400, colors: 96, bayer: 4 },
  medium: { fps: 8, width: 280, colors: 64, bayer: 5 },
  small: { fps: 6, width: 180, colors: 40, bayer: 5 },
}

function filterFor(level: CompressLevel) {
  const preset = PRESETS[level]
  return `fps=${preset.fps},scale='min(${preset.width},iw)':-2:flags=lanczos,setsar=1,split[s0][s1];[s0]palettegen=max_colors=${preset.colors}:stats_mode=diff[p];[s1][p]paletteuse=dither=bayer:bayer_scale=${preset.bayer}`
}

function filenameFor(id: string, level: CompressLevel, ext: "gif" | "jpg" | "png") {
  const suffix = level === "medium" ? "-m" : level === "small" ? "-s" : ""
  return `x-${id}${suffix}.${ext}`
}

export async function convertStatus(
  status: ParsedStatus,
  compress: CompressLevel = "clear"
): Promise<{
  bytes: Buffer
  contentType: string
  meta: SaveMeta
}> {
  const media = await loadMedia(status)
  const file = await downloadMedia(media.url)
  const sniffed = sniff(file)
  const dir = await mkdtemp(join(tmpdir(), "save-gif-"))
  try {
    if (sniffed === "mp4") {
      const input = join(dir, "input.mp4")
      await writeFile(input, file)
      const seconds = await probeSeconds(input)
      if (seconds > MAX_SECONDS) {
        throw new SaveError("这条超过 20 秒，转成 GIF 会太大。", 413)
      }
      const kind = media.kind === "video" ? "video" : "gif"
      return await gifFromMotion(input, dir, compress, Math.round(seconds), status, kind)
    }

    if (sniffed === "gif") {
      if (compress === "clear") {
        return {
          bytes: file,
          contentType: "image/gif",
          meta: {
            kind: "gif",
            filename: filenameFor(status.id, "clear", "gif"),
            bytes: file.byteLength,
            seconds: 0,
            screenName: status.screenName,
            compress: "clear",
          },
        }
      }
      const input = join(dir, "input.gif")
      await writeFile(input, file)
      return await gifFromMotion(input, dir, compress, 0, status, "gif")
    }

    if (sniffed === "jpeg" || sniffed === "png") {
      const ext = sniffed === "png" ? "png" : "jpg"
      return {
        bytes: file,
        contentType: sniffed === "png" ? "image/png" : "image/jpeg",
        meta: {
          kind: "photo",
          filename: filenameFor(status.id, "clear", ext),
          bytes: file.byteLength,
          seconds: 0,
          screenName: status.screenName,
          compress: "clear",
        },
      }
    }

    throw new SaveError("这条媒体的格式认不出来。", 415)
  } finally {
    await rm(dir, { recursive: true, force: true })
  }
}

async function gifFromMotion(
  input: string,
  dir: string,
  requested: CompressLevel,
  seconds: number,
  status: ParsedStatus,
  kind: "gif" | "video"
) {
  const sequence: CompressLevel[] =
    requested === "small" ? ["small"] : requested === "medium" ? ["medium", "small"] : ["clear", "medium", "small"]
  const gifPath = join(dir, "out.gif")
  let gif = Buffer.alloc(0)
  let used: CompressLevel = requested
  for (const level of sequence) {
    await encodeGif(input, gifPath, filterFor(level))
    gif = await readFile(gifPath)
    used = level
    if (gif.byteLength <= MAX_GIF_BYTES) break
  }
  if (gif.byteLength < 100 || gif.byteLength > MAX_GIF_BYTES) {
    throw new SaveError("转出来的 GIF 太大，换一档压缩，或换一条再试。", 413)
  }
  return {
    bytes: gif,
    contentType: "image/gif",
    meta: {
      kind,
      filename: filenameFor(status.id, used, "gif"),
      bytes: gif.byteLength,
      seconds,
      screenName: status.screenName,
      compress: used,
    },
  }
}

async function loadMedia(status: ParsedStatus): Promise<RemoteMedia> {
  const urls = tweetEndpoints(status)
  let last: SaveError | null = null
  for (const url of urls) {
    try {
      const json = await fetchJson(url)
      const items = extractMedia(json)
      const picked = pickMedia(items, status.index)
      if (picked) return picked
      last = new SaveError("这条帖子里没有 GIF、视频或图片。", 404)
    } catch (error) {
      last =
        error instanceof SaveError
          ? error
          : new SaveError("读不到这条帖子，可能已被删除，或 X 暂时不让读取。", 502)
    }
  }
  throw last ?? new SaveError("读不到这条帖子，可能已被删除，或 X 暂时不让读取。", 502)
}

function tweetEndpoints(status: ParsedStatus): string[] {
  const fx = new URL("https://api.fxtwitter.com/")
  const vx = new URL("https://api.vxtwitter.com/")
  if (status.screenName) {
    fx.pathname = `/${status.screenName}/status/${status.id}`
    vx.pathname = `/${status.screenName}/status/${status.id}`
  } else {
    fx.pathname = `/status/${status.id}`
    vx.pathname = `/Twitter/status/${status.id}`
  }
  return [fx.toString(), vx.toString()]
}

async function fetchJson(url: string): Promise<unknown> {
  const parsed = new URL(url)
  if (
    parsed.protocol !== "https:" ||
    (parsed.hostname !== "api.fxtwitter.com" &&
      parsed.hostname !== "api.vxtwitter.com")
  ) {
    throw new SaveError("读不到这条帖子。", 502)
  }
  const response = await fetch(parsed, {
    redirect: "manual",
    signal: AbortSignal.timeout(12_000),
    headers: {
      accept: "application/json",
      "user-agent": "SaveGif/1.0",
    },
  })
  if (response.status !== 200) {
    throw new SaveError("读不到这条帖子，可能已被删除，或 X 暂时不让读取。", 502)
  }
  return response.json()
}

function extractMedia(json: unknown): RemoteMedia[] {
  if (!json || typeof json !== "object") return []
  const record = json as Record<string, unknown>
  const tweet =
    record.tweet && typeof record.tweet === "object"
      ? (record.tweet as Record<string, unknown>)
      : record
  const media =
    tweet.media && typeof tweet.media === "object"
      ? (tweet.media as Record<string, unknown>)
      : null
  const all = Array.isArray(media?.all)
    ? media.all
    : Array.isArray(tweet.media_extended)
      ? tweet.media_extended
      : []
  const items: RemoteMedia[] = []
  for (const entry of all) {
    if (!entry || typeof entry !== "object") continue
    const item = entry as Record<string, unknown>
    const kind = normalizeKind(item.type)
    const url = typeof item.url === "string" ? item.url : ""
    if (!kind || !url) continue
    items.push({ kind, url })
  }
  return items
}

function normalizeKind(type: unknown): RemoteMedia["kind"] | null {
  if (typeof type !== "string") return null
  const value = type.toLowerCase()
  if (value === "gif" || value === "animated_gif") return "gif"
  if (value === "video") return "video"
  if (value === "photo" || value === "image") return "photo"
  return null
}

function pickMedia(items: RemoteMedia[], index: number | null): RemoteMedia | null {
  if (items.length === 0) return null
  if (index && index <= items.length) return items[index - 1]
  return (
    items.find((item) => item.kind === "gif") ??
    items.find((item) => item.kind === "video") ??
    items[0]
  )
}

async function downloadMedia(rawUrl: string): Promise<Buffer> {
  let current = assertMediaUrl(rawUrl)
  for (let hop = 0; hop < 3; hop += 1) {
    const response = await fetch(current, {
      redirect: "manual",
      signal: AbortSignal.timeout(25_000),
      headers: {
        accept: "*/*",
        "user-agent": "SaveGif/1.0",
      },
    })
    if (response.status >= 300 && response.status < 400) {
      const location = response.headers.get("location")
      if (!location) throw new SaveError("视频地址跳转失败。", 502)
      current = assertMediaUrl(new URL(location, current).toString())
      continue
    }
    if (!response.ok || !response.body) {
      throw new SaveError("视频下载失败。", 502)
    }
    const declared = Number(response.headers.get("content-length") || "0")
    if (Number.isFinite(declared) && declared > MAX_MEDIA_BYTES) {
      throw new SaveError("视频太大，没法转成 GIF。", 413)
    }
    const reader = response.body.getReader()
    const chunks: Buffer[] = []
    let total = 0
    while (true) {
      const { done, value } = await reader.read()
      if (done) break
      total += value.byteLength
      if (total > MAX_MEDIA_BYTES) {
        await reader.cancel()
        throw new SaveError("视频太大，没法转成 GIF。", 413)
      }
      chunks.push(Buffer.from(value))
    }
    return Buffer.concat(chunks)
  }
  throw new SaveError("视频地址跳转失败。", 502)
}

function assertMediaUrl(raw: string): string {
  let url: URL
  try {
    url = new URL(raw)
  } catch {
    throw new SaveError("视频地址无效。", 502)
  }
  if (url.protocol !== "https:" || url.username || url.password) {
    throw new SaveError("视频地址无效。", 502)
  }
  if (url.port && url.port !== "443") {
    throw new SaveError("视频地址无效。", 502)
  }
  if (!MEDIA_HOSTS.has(url.hostname)) {
    throw new SaveError("视频地址无效。", 502)
  }
  if (url.pathname.includes("..") || url.pathname.includes("\\")) {
    throw new SaveError("视频地址无效。", 502)
  }
  return url.toString()
}

function sniff(buf: Buffer): "mp4" | "gif" | "jpeg" | "png" | "unknown" {
  if (buf.length >= 6 && buf.subarray(0, 3).toString("ascii") === "GIF") return "gif"
  if (buf.length >= 2 && buf[0] === 0xff && buf[1] === 0xd8) return "jpeg"
  if (
    buf.length >= 4 &&
    buf[0] === 0x89 &&
    buf[1] === 0x50 &&
    buf[2] === 0x4e &&
    buf[3] === 0x47
  ) {
    return "png"
  }
  if (buf.subarray(0, 32).includes(Buffer.from("ftyp"))) return "mp4"
  return "unknown"
}

async function probeSeconds(input: string): Promise<number> {
  const bin = await ffmpegBin()
  try {
    await exec(bin, ["-hide_banner", "-i", input], { maxBuffer: 1024 * 1024 })
  } catch (error) {
    const stderr = stderrOf(error)
    const match = /Duration:\s+(\d+):(\d+):(\d+(?:\.\d+)?)/.exec(stderr)
    if (!match) return 0
    const hours = Number(match[1])
    const minutes = Number(match[2])
    const seconds = Number(match[3])
    return hours * 3600 + minutes * 60 + seconds
  }
  return 0
}

async function encodeGif(input: string, output: string, filter: string) {
  const bin = await ffmpegBin()
  try {
    await exec(
      bin,
      ["-y", "-hide_banner", "-loglevel", "error", "-t", "15", "-i", input, "-vf", filter, "-loop", "0", output],
      { timeout: 40_000, maxBuffer: 4 * 1024 * 1024 }
    )
  } catch {
    throw new SaveError("视频转 GIF 失败了，换一条链接再试。", 500)
  }
}

async function ffmpegBin(): Promise<string> {
  if (ffmpegStatic) {
    try {
      await access(ffmpegStatic)
      return ffmpegStatic
    } catch {
      // The published host may already have ffmpeg on PATH.
    }
  }
  return "ffmpeg"
}

function stderrOf(error: unknown): string {
  if (!error || typeof error !== "object" || !("stderr" in error)) return ""
  const stderr = (error as { stderr?: unknown }).stderr
  if (typeof stderr === "string") return stderr
  if (Buffer.isBuffer(stderr)) return stderr.toString("utf8")
  return ""
}
