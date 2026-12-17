# 存 GIF

安卓应用。把 X（Twitter）上的 GIF 链接转成真正的 GIF，太大可以压缩，确认后再保存到相册。

X 上的 GIF 下载下来其实是 MP4 视频。这个应用在手机上读取帖子、抽出画面、做成 GIF，然后问你要不要放进相册的「存GIF」文件夹。

## 怎么用

1. 用 Android Studio 打开这个项目，菜单选 **Build → Build Bundle(s) / APK(s) → Build APK(s)**。
2. 调试包在 `app/build/outputs/apk/debug/app-debug.apk`，拷到手机安装。
3. 在 X 或微信里复制 GIF 帖子链接。
4. 打开「存 GIF」，点最上方的「打开链接」，或把链接粘贴进输入框。也可以从别的应用把文字分享到「存 GIF」。
5. 点「保存为 GIF」。预览出来后，如果太大，点「压缩」或「更小」。
6. 确认「保存到手机」。

手机系统自己弹出的「打开网址」浮条，普通应用替换不了。应用顶部的「打开链接」会读取剪贴板里的 X 链接。

## 自己编译

需要 JDK 17 或更高，以及 Android SDK（compileSdk 35）。Android Studio 会自己准备 SDK。

命令行：

```bash
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew assembleDebug
```

生成的安装包：

```text
app/build/outputs/apk/debug/app-debug.apk
```

装到手机后，系统设置里允许「存 GIF」打开 `x.com` 链接，点开帖子时就可以选这个应用。
