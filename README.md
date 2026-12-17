# 存 GIF / Save GIF

[中文说明书](#中文说明书) · [English](#english)

安卓应用。把 X（Twitter）上的 GIF 链接转成真正的 GIF，太大可以压缩，确认后再保存到相册。适用于 Android 8.0 及以上。

An Android app. It turns an X (Twitter) GIF link into a real GIF, lets you shrink it if the file is too big, and asks before saving it to the gallery. Requires Android 8.0 or later.

## 中文说明书

X 上的 GIF 下载下来其实是一段 MP4 视频。这个应用在手机上读取帖子、抽出画面、做成 GIF，然后问你要不要放进相册的「存GIF」文件夹。

### 安装

到 [Releases](https://github.com/hushtian/save-gif/releases) 下载 `save-gif.apk`，传到手机后打开安装。

直接下载：

```text
https://github.com/hushtian/save-gif/releases/latest/download/save-gif.apk
```

手机如果提示「禁止安装未知应用」，到系统设置里允许浏览器或文件管理器安装应用。第一次安装后，以后的新包可以直接覆盖，不用先卸载。

安装包由 GitHub Actions 在每次推送到 `main` 时编译。编译还没结束时，Releases 里暂时没有文件，等 [Actions](https://github.com/hushtian/save-gif/actions) 里的「编译安装包」变绿即可。

### 使用

1. 在 X 或微信里复制 GIF 帖子的链接。例如 `https://x.com/用户名/status/数字/photo/1`。
2. 打开「存 GIF」。
3. 点最上方的「打开链接」。剪贴板里的 X 链接会填进输入框。也可以自己粘贴，或从微信把这段文字分享到「存 GIF」。
4. 点「保存为 GIF」。手机会下载视频并转成 GIF，一般几秒钟。
5. 看预览。文件太大就点「压缩」或「更小」，预览会换成更小的那一档。
6. 点「保存到手机」，在弹出的确认里再点一次「保存到手机」。

保存之后，到相册的「存GIF」文件夹里找。文件名类似 `x-帖子编号.gif`，压缩档是 `x-帖子编号-m.gif`，更小档是 `x-帖子编号-s.gif`。

三档大小：

| 按钮 | 效果 |
| --- | --- |
| 清晰 | 较宽的画面，颜色更多，文件最大 |
| 压缩 | 画面窄一些，文件大约是清晰档的一小半 |
| 更小 | 画面更窄、颜色更少，文件最小 |

如果这条其实是一张静图，应用会直接让你保存原图，不显示这三档。

### 说明

- 手机系统自己弹出的「打开网址」浮条，普通应用替换不了。打开本应用后，点最上方的「打开链接」。
- 从别的应用把文字分享到「存 GIF」，链接也会填进输入框。
- 在系统设置里允许「存 GIF」打开 `x.com` 链接后，点开帖子时可以选择这个应用。
- 超过 20 秒的视频不会转，避免 GIF 过大。下载超过 25 MB 也会停掉。
- 下载下来的视频先放在应用内部，相册里看不到。只有点「保存到手机」并确认之后，GIF 才会出现在相册的「存GIF」文件夹。
- 如果这台手机解不开画面、做不出 GIF，页面上会出现「把原视频存到相册」。确认后，到相册的「视频」里找「存GIF」文件夹，文件名类似 `x-帖子编号.mp4`。
- 访问 X 需要你平时能打开 X 的网络。应用只向 X 的视频地址和公开的帖子接口发请求。
- Android 9 及更早的系统，第一次保存时会请求存储权限。

### 自己编译

需要 JDK 17 或更高，以及 Android SDK（compileSdk 35、build-tools 35.0.0）。用 Android Studio 打开这个项目即可，SDK 不全时它会提示安装。

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleRelease
```

安装包在 `app/build/outputs/apk/release/app-release.apk`。调试包用 `./gradlew assembleDebug`，输出在 `app/build/outputs/apk/debug/app-debug.apk`。

### GitHub 自动编译

`.github/workflows/apk.yml` 会在推送到 `main` 时：

1. 跑编码器测试。
2. 编译签名过的 release 安装包。
3. 把 `save-gif.apk` 挂到本次 Actions 的构建产物里。
4. 更新 Releases 里标签为 `apk` 的那一版，并把它标成最新版本。

仓库里的 `release.keystore` 用来给这个安装包签名，密码是 `save-gif`。签名固定之后，以后下载的新包才能覆盖安装。这是给个人安装用的密钥，写在仓库里，不要拿去上架应用商店。

## English

A GIF on X downloads as an MP4 video. This app reads the post on the phone, pulls out the frames, builds a GIF, and asks whether to put it in the gallery folder named 存GIF.

### Install

Download `save-gif.apk` from [Releases](https://github.com/hushtian/save-gif/releases), copy it to the phone, and open it.

Direct download:

```text
https://github.com/hushtian/save-gif/releases/latest/download/save-gif.apk
```

If the phone says unknown apps are blocked, allow the browser or file manager to install apps in system settings. After the first install, a newer package replaces the old one. You do not uninstall first.

GitHub Actions builds the package on every push to `main`. Until that run is green, Releases has no file yet. Watch [Actions](https://github.com/hushtian/save-gif/actions) for the workflow named 编译安装包.

### Use

1. Copy the GIF post link from X or another app. Example: `https://x.com/name/status/123/photo/1`.
2. Open Save GIF. The app name on the phone is 存 GIF.
3. Tap 打开链接 at the top. The X link on the clipboard is filled into the box. You can also paste it yourself, or share the text into 存 GIF.
4. Tap 保存为 GIF. The phone downloads the video and turns it into a GIF. This usually takes a few seconds.
5. Look at the preview. If the file is too big, tap 压缩 or 更小. The preview switches to that smaller version.
6. Tap 保存到手机, then tap 保存到手机 again in the confirmation.

The file lands in the gallery folder 存GIF. Names look like `x-<post id>.gif`. The compressed file is `x-<post id>-m.gif`. The smallest file is `x-<post id>-s.gif`.

Size choices:

| Button | Result |
| --- | --- |
| 清晰 | Wider picture, more colors, largest file |
| 压缩 | Narrower picture, often well under half the clear file |
| 更小 | Narrowest picture, fewest colors, smallest file |

If the post is a still photo, the app offers to save the original image and hides these three buttons.

### Notes

- The system chip that says “open this link” is drawn by the phone, and a normal app cannot replace it. Open this app and tap 打开链接.
- Sharing text into 存 GIF also fills the link box.
- If the system is allowed to open `x.com` links with 存 GIF, tapping a post can offer this app.
- Videos longer than 20 seconds are refused, so the GIF does not become huge. Downloads over 25 MB stop as well.
- The downloaded video stays inside the app until you confirm a save. The gallery does not show it before that.
- If this phone cannot turn the video into a GIF, the screen offers 把原视频存到相册. After you confirm, look under the gallery’s videos, in the folder 存GIF. The name looks like `x-<post id>.mp4`.
- Reaching X needs the same network you already use to open X. The app only requests X video hosts and the public post APIs.
- On Android 9 and earlier, the first save asks for storage permission.

### Build it yourself

You need JDK 17 or newer and the Android SDK (compileSdk 35, build-tools 35.0.0). Open the project in Android Studio. It will offer to install anything missing.

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleRelease
```

The package is `app/build/outputs/apk/release/app-release.apk`. A debug package comes from `./gradlew assembleDebug` at `app/build/outputs/apk/debug/app-debug.apk`.

### Automatic builds

`.github/workflows/apk.yml` runs on every push to `main`. It:

1. Runs the encoder tests.
2. Builds a signed release package.
3. Uploads `save-gif.apk` as that run’s artifact.
4. Updates the Release tagged `apk` and marks it as the latest release.

`release.keystore` signs that package. The password is `save-gif`. The signature stays the same, so a newer download can replace the installed app. The key is in the repository for personal installs. Do not use it to publish on an app store.
