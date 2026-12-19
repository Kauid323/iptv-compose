# 天翼看家 · 手机版（Compose 重写）

“天翼看家”手机监控客户端的 Kotlin + Jetpack Compose + Material 3 Expressive 重写。
竖屏手机 UI：底部导航（监控 / 回看 / 轮巡 / 我的），触屏操作。

## 功能

- 扫码登录 / 短信验证码登录（天翼看家新协议，XXTEA + HmacSHA256 签名）
- 实时监控 2×2 四宫格 + 全部设备列表，支持添加、更换、删除画面
- 全屏监控：高清/标清切换、PTZ 方向控制
- 云回看：设备与日期筛选、录像列表、AES 解密播放
- 设备轮巡：至少 5 台、最多 100 台，4 宫格定时轮播
- 设置：实时/云回看硬解软解、隐私政策、服务协议、退出登录

## 构建

GitHub Actions 会自动构建 Debug 与 Release 签名 APK（见 `.github/workflows/build.yml`）：

- Debug artifact：`kanjia-compose-debug`
- Release artifact：`kanjia-compose-release`

Release 签名：如果仓库 Secrets 中配置了 `RELEASE_KEYSTORE_BASE64`（keystore 的 base64），
会使用这把固定证书；否则每次构建生成临时证书（此时新 release 覆盖安装前需先卸载旧版）。
可选 Secrets：`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_PASSWORD`（默认 `kanjia-2026`）。

产物：
- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`

## 说明

- 协议与加密参数来自原客户端逆向结果，接口地址为 `https://ehome.21cn.com`。
- 旧平台（platform=1）设备通过旧版 AES 协议获取设备、状态与云回看列表；
  实时取流仍优先走 `getDeviceMediaUrl`。
- 本项目为第三方重写版本，与天翼看家官方无隶属关系，仅用于学习交流。
