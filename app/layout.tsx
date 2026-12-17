import type { Metadata, Viewport } from "next"
import "./globals.css"

export const metadata: Metadata = {
  title: "存 GIF",
  description: "把 X 上的 GIF 链接转成真正的 GIF，确认后保存到手机。",
  applicationName: "存 GIF",
  manifest: "/manifest.webmanifest",
  appleWebApp: {
    capable: true,
    title: "存 GIF",
    statusBarStyle: "default",
  },
  icons: {
    icon: [
      { url: "/icon.svg", type: "image/svg+xml" },
      { url: "/icon-192.png", sizes: "192x192", type: "image/png" },
    ],
    apple: "/icon-192.png",
  },
}

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  themeColor: "#e7e4de",
  viewportFit: "cover",
}

export default function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode
}>) {
  return (
    <html lang="zh-CN" className="h-full antialiased">
      <body className="min-h-dvh">{children}</body>
    </html>
  )
}
