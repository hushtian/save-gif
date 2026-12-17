export type ParsedStatus = {
  screenName: string | null
  id: string
  index: number | null
  display: string
}

const STATUS_RE =
  /(?:https?:\/\/)?(?:www\.|mobile\.)?(?:x|twitter)\.com\/([A-Za-z0-9_]{1,15}|i)\/status\/(\d{5,22})(?:\/(?:photo|video)\/(\d{1,2}))?/i

export function parseXStatus(input: string): ParsedStatus | null {
  const match = STATUS_RE.exec(input.trim())
  if (!match) return null
  const rawName = match[1]
  const id = match[2]
  const indexRaw = match[3]
  const screenName = rawName.toLowerCase() === "i" ? null : rawName
  const index = indexRaw ? Number(indexRaw) : null
  if (index !== null && (!Number.isInteger(index) || index < 1 || index > 20)) {
    return null
  }
  const base = screenName
    ? `https://x.com/${screenName}/status/${id}`
    : `https://x.com/i/status/${id}`
  return {
    screenName,
    id,
    index,
    display: index ? `${base}/photo/${index}` : base,
  }
}
