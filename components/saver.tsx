"use client"

import { useMemo, useState } from "react"
import { Loader2 } from "lucide-react"
import { Button } from "@/components/ui/button"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog"
import { Input } from "@/components/ui/input"
import { parseXStatus } from "@/lib/x-url"

const SAMPLE =
  "https://x.com/Jan21_27/status/2133054748484112821/photo/1"

type CompressLevel = "clear" | "medium" | "small"

const LEVELS: { id: CompressLevel; label: string }[] = [
  { id: "clear", label: "清晰" },
  { id: "medium", label: "压缩" },
  { id: "small", label: "更小" },
]

type Meta = {
  kind: "gif" | "video" | "photo"
  filename: string
  bytes: number
  seconds: number
  screenName: string | null
  compress: CompressLevel
}

type Ready = {
  url: string
  blob: Blob
  meta: Meta
}

export function Saver({ initialText }: { initialText: string }) {
  const initial = parseXStatus(initialText)?.display ?? ""
  const [url, setUrl] = useState(initial)
  const [hint, setHint] = useState(
    initial ? "链接已经在输入框里，点下面的保存为 GIF 就行。" : ""
  )
  const [phase, setPhase] = useState<"idle" | "working" | "error">("idle")
  const [error, setError] = useState("")
  const [ready, setReady] = useState<Ready | null>(null)
  const [askSave, setAskSave] = useState(false)
  const [saved, setSaved] = useState(false)
  const [workingLabel, setWorkingLabel] = useState("正在转成 GIF")

  const parsed = useMemo(() => parseXStatus(url), [url])
  const filled = Boolean(parsed)

  async function readClipboard(quiet: boolean) {
    try {
      const text = await navigator.clipboard.readText()
      const next = parseXStatus(text)
      if (!next) {
        if (!quiet) setHint("剪贴板里没有 X 的帖子链接。")
        return
      }
      setUrl(next.display)
      setHint("已经把复制的链接填进输入框。")
      setError("")
    } catch {
      if (!quiet) setHint("这个浏览器不让直接读剪贴板。长按输入框，选粘贴。")
    }
  }

  async function convert(nextLevel: CompressLevel, ask: boolean) {
    if (!parsed || phase === "working") return
    setWorkingLabel(nextLevel === "clear" ? "正在转成 GIF" : "正在压缩")
    setPhase("working")
    setError("")
    setSaved(false)
    setAskSave(false)
    try {
      const response = await fetch("/api/convert", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ url: parsed.display, compress: nextLevel }),
        signal: AbortSignal.timeout(50_000),
      })
      const type = response.headers.get("content-type") || ""
      if (!response.ok || !type.startsWith("image/")) {
        const data = (await response.json().catch(() => null)) as { error?: string } | null
        throw new Error(data?.error || "转换失败了，过一会儿再试。")
      }
      const meta = readMeta(response.headers.get("x-save-meta"))
      const blob = await response.blob()
      const objectUrl = URL.createObjectURL(blob)
      setReady((current) => {
        if (current) URL.revokeObjectURL(current.url)
        return { url: objectUrl, blob, meta }
      })
      setAskSave(ask)
      setPhase("idle")
    } catch (caught) {
      const message =
        caught instanceof Error && caught.name === "TimeoutError"
          ? "转换超时了。这条视频可能太长，换一条再试。"
          : caught instanceof Error && caught.message
            ? caught.message
            : "转换失败了，过一会儿再试。"
      setError(message === "Failed to fetch" ? "网络中断了，再点一次保存为 GIF。" : message)
      setPhase("error")
    }
  }

  function download() {
    if (!ready) return
    const link = document.createElement("a")
    link.href = ready.url
    link.download = ready.meta.filename
    document.body.appendChild(link)
    link.click()
    link.remove()
    setSaved(true)
    setAskSave(false)
  }

  const kindLabel =
    ready?.meta.kind === "photo"
      ? "这是一张静图，不是 GIF。可以原图保存到手机。"
      : ready?.meta.kind === "video"
        ? "这是一段视频，已经转成 GIF。"
        : "这条 GIF 在 X 上下载下来是视频，已经转成真正的 GIF。"

  return (
    <main className="min-h-dvh bg-[#e7e4de] text-[#1c1917]">
      <div className="mx-auto flex min-h-dvh w-full max-w-md flex-col px-4 pb-8">
        <div className="sticky top-0 z-20 -mx-4 bg-[#e7e4de]/95 px-4 pt-[max(0.75rem,env(safe-area-inset-top))] pb-3 backdrop-blur-md">
          <div className="flex justify-center">
            <button
              type="button"
              onClick={() => void readClipboard(false)}
              className="flex items-center gap-2 rounded-full bg-white py-1.5 pr-4 pl-1.5 shadow-[0_8px_24px_rgba(40,30,10,0.12)] ring-1 ring-black/5"
            >
              <span className="grid size-8 place-items-center rounded-[10px] bg-[#1d4ed8] text-sm font-semibold text-white">
                G
              </span>
              <span className="text-[15px] font-medium">
                {filled ? "已填入链接" : "打开链接"}
              </span>
            </button>
          </div>
          {hint ? (
            <p className="mt-2 text-center text-xs leading-5 text-[#57534e]">{hint}</p>
          ) : null}
        </div>

        <section className="flex flex-1 flex-col rounded-[28px] bg-white px-5 pt-6 pb-5 shadow-[0_16px_40px_rgba(40,30,10,0.06)]">
          <div className="flex items-center gap-3">
            <div className="grid size-12 place-items-center rounded-2xl bg-[#1d4ed8] text-lg font-semibold text-white">
              G
            </div>
            <div>
              <h1 className="text-xl font-semibold tracking-tight">存 GIF</h1>
              <p className="text-sm text-[#78716c]">X 上的 GIF，存成真正的 GIF</p>
            </div>
          </div>

          <p className="mt-4 text-sm leading-6 text-[#44403c]">
            复制 X 上的 GIF 链接。那种链接下载下来是视频，这里会转成 GIF，再问你要不要保存到手机。
          </p>

          <form
            className="mt-5 flex flex-col gap-3"
            onSubmit={(event) => {
              event.preventDefault()
              void convert("clear", true)
            }}
          >
            <label className="text-sm font-medium" htmlFor="status-url">
              GIF 链接
            </label>
            <Input
              id="status-url"
              value={url}
              onChange={(event) => {
                setUrl(event.target.value)
                setSaved(false)
              }}
              placeholder="粘贴 x.com 的帖子链接"
              inputMode="url"
              autoCapitalize="off"
              autoCorrect="off"
              spellCheck={false}
              disabled={phase === "working"}
              className="h-12 rounded-xl px-3 text-base"
            />
            {url.trim() && !parsed ? (
              <p className="text-sm text-[#b45309]">这还不是 X 的帖子链接。</p>
            ) : null}
            {parsed?.screenName ? (
              <p className="text-sm text-[#57534e]">识别到 @{parsed.screenName} 的帖子</p>
            ) : null}

            <Button
              type="submit"
              disabled={!parsed || phase === "working"}
              className="h-12 rounded-xl text-base"
            >
              {phase === "working" ? (
                <>
                  <Loader2 className="animate-spin" />
                  {workingLabel}
                </>
              ) : (
                "保存为 GIF"
              )}
            </Button>
          </form>

          {phase === "working" ? (
            <p className="mt-3 text-sm leading-6 text-[#57534e]" aria-live="polite">
              {workingLabel === "正在压缩"
                ? "正在按你选的大小重新做 GIF。"
                : "正在下载视频并转成 GIF，一般几秒钟。"}
            </p>
          ) : null}

          {error ? (
            <p className="mt-3 rounded-xl bg-[#fef2f2] px-3 py-2 text-sm leading-6 text-[#b91c1c]" role="alert">
              {error}
            </p>
          ) : null}

          {ready ? (
            <div className="mt-5">
              {/* Blob preview from a just-converted file; next/image cannot load object URLs. */}
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img
                src={ready.url}
                alt={ready.meta.kind === "photo" ? "原图预览" : "转好的 GIF 预览"}
                className="max-h-80 w-full rounded-2xl bg-[#f5f5f4] object-contain"
              />
              <p className="mt-3 text-sm leading-6 text-[#44403c]">
                {kindLabel}
                {ready.meta.seconds > 0 ? `大约 ${ready.meta.seconds} 秒。` : ""}
                {`这一档是${levelName(ready.meta.compress)}，文件 ${formatSize(ready.meta.bytes)}。`}
              </p>
              {ready.meta.kind === "photo" ? null : (
                <div className="mt-3">
                  <p className="mb-2 text-sm font-medium">大小</p>
                  <div className="grid grid-cols-3 gap-2" role="group" aria-label="GIF 大小">
                    {LEVELS.map((item) => {
                      const selected = ready.meta.compress === item.id
                      return (
                        <Button
                          key={item.id}
                          type="button"
                          variant={selected ? "default" : "outline"}
                          disabled={phase === "working"}
                          className="h-10 rounded-xl"
                          onClick={() => {
                            if (!selected) void convert(item.id, false)
                          }}
                        >
                          {item.label}
                        </Button>
                      )
                    })}
                  </div>
                  <p className="mt-2 text-sm leading-6 text-[#78716c]">
                    文件太大就点「压缩」或「更小」，预览会换成更小的 GIF。
                  </p>
                </div>
              )}
              {saved ? (
                <p className="mt-2 text-sm text-[#166534]">
                  已开始下载。在手机的下载目录里可以找到这个文件。
                </p>
              ) : (
                <Button
                  type="button"
                  variant="outline"
                  className="mt-3 h-11 w-full rounded-xl"
                  onClick={() => setAskSave(true)}
                >
                  保存到手机
                </Button>
              )}
            </div>
          ) : (
            <div className="mt-6 rounded-2xl border border-dashed border-[#d6d3d1] px-4 py-5 text-sm leading-6 text-[#78716c]">
              转好的 GIF 会显示在这里。想先看效果，可以
              <button
                type="button"
                className="mx-1 font-medium text-[#1d4ed8] underline-offset-2 hover:underline"
                onClick={() => {
                  setUrl(SAMPLE)
                  setHint("示例链接已填入，点保存为 GIF。")
                  setError("")
                }}
              >
                填入示例链接
              </button>
              。
            </div>
          )}

          <ol className="mt-6 space-y-2 text-sm leading-6 text-[#57534e]">
            <li>1. 在 X 或微信里复制 GIF 帖子链接。</li>
            <li>2. 回到这里，点最上方的「打开链接」，链接会进输入框。</li>
            <li>3. 点「保存为 GIF」。太大就点「压缩」或「更小」，再决定要不要下载到手机。</li>
          </ol>
        </section>

        <p className="px-2 pt-4 text-center text-xs leading-5 text-[#78716c]">
          手机系统顶部那条「打开网址」是系统弹的。用浏览器打开本页，复制链接后再点这里最上方的「打开链接」，链接会自动填好。
        </p>
      </div>

      <Dialog open={askSave} onOpenChange={setAskSave}>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>
              {ready?.meta.kind === "photo" ? "保存图片到手机？" : "保存 GIF 到手机？"}
            </DialogTitle>
            <DialogDescription>
              {ready
                ? `${levelName(ready.meta.compress)}这一档大约 ${formatSize(ready.meta.bytes)}。点保存后，手机会把它下载到本地。`
                : "点保存后，手机会把它下载到本地。"}
            </DialogDescription>
          </DialogHeader>
          <DialogFooter className="flex-col sm:flex-col">
            <Button type="button" className="h-11 rounded-xl" onClick={download}>
              保存到手机
            </Button>
            <Button
              type="button"
              variant="outline"
              className="h-11 rounded-xl"
              onClick={() => setAskSave(false)}
            >
              先不保存
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </main>
  )
}

function readMeta(value: string | null): Meta {
  const fallback: Meta = {
    kind: "gif",
    filename: "x.gif",
    bytes: 0,
    seconds: 0,
    screenName: null,
    compress: "clear",
  }
  if (!value) return fallback
  try {
    const parsed = JSON.parse(atob(value)) as Partial<Meta>
    if (parsed.kind !== "gif" && parsed.kind !== "video" && parsed.kind !== "photo") {
      return fallback
    }
    return {
      kind: parsed.kind,
      filename:
        typeof parsed.filename === "string" &&
        /^x-\d+(?:-m|-s)?\.(gif|jpg|png)$/.test(parsed.filename)
          ? parsed.filename
          : fallback.filename,
      bytes: typeof parsed.bytes === "number" ? parsed.bytes : 0,
      seconds: typeof parsed.seconds === "number" ? parsed.seconds : 0,
      screenName: typeof parsed.screenName === "string" ? parsed.screenName : null,
      compress:
        parsed.compress === "medium" || parsed.compress === "small" ? parsed.compress : "clear",
    }
  } catch {
    return fallback
  }
}

function levelName(level: CompressLevel) {
  if (level === "medium") return "压缩"
  if (level === "small") return "更小"
  return "清晰"
}

function formatSize(bytes: number) {
  if (bytes <= 0) return "大小未知"
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`
}
