import { Saver } from "@/components/saver"

export default async function Home({
  searchParams,
}: {
  searchParams: Promise<Record<string, string | string[] | undefined>>
}) {
  const params = await searchParams
  const initialText = ["url", "text", "title"]
    .map((key) => {
      const value = params[key]
      return Array.isArray(value) ? value[0] : value
    })
    .filter((value): value is string => Boolean(value))
    .join("\n")

  return <Saver initialText={initialText} />
}
