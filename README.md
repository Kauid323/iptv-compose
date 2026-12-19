# 天翼看家 · Compose

“天翼看家”TV 监控客户端的 Kotlin + Jetpack Compose + Material 3 Expressive 重写。

## 功能

- 扫码登录 / 短信验证码登录（天翼看家新协议，XXTEA + HmacSHA256 签名）
- 实时监控 1/4 宫格，支持添加、更换、删除画面
- 全屏监控：高清/标清切换、PTZ 方向控制
- 云回看：设备与日期筛选、录像列表、AES 解密播放
- 设备轮巡：至少 5 台、最多 100 台，4 宫格定时轮播
- 设置：实时/云回看硬解软解、隐私政策、服务协议、退出登录

## 构建

GitHub Actions 会自动构建 Debug APK（见 `.github/workflows/build.yml`）。

本地构建：

```bash
export ANDROID_HOME=/path/to/android-sdk
export USE_CN_MIRROR=1   # 国内网络可选，走 Aliyun Maven 镜像
./gradlew :app:assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

## 说明

- 协议与加密参数来自原客户端逆向结果，接口地址为 `https://ehome.21cn.com`。
- 旧平台（platform=1）设备通过旧版 AES 协议获取设备、状态与云回看列表；
  实时取流仍优先走 `getDeviceMediaUrl`。
- 本项目为第三方重写版本，与天翼看家官方无隶属关系，仅用于学习交流。
