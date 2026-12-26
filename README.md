# 天翼看家 · 手机版（Compose 重写）

“天翼看家”手机监控客户端的 Kotlin + Jetpack Compose + Material 3 Expressive 重写。
竖屏手机 UI：底部导航（监控 / 回看 / 轮巡 / 我的），触屏操作。

## 功能

- 扫码登录 / 短信验证码登录（天翼看家新协议，XXTEA + HmacSHA256 签名）
- 实时监控 2×2 四宫格 + 全部设备列表，支持添加、更换、删除画面
- 全屏监控：点击画面进入独立播放页，支持高清/标清切换、PTZ 方向控制；
  横竖屏只通过顶栏右侧的旋转按钮手动切换（不随传感器自动旋转），点按画面可隐藏/显示顶栏和 PTZ，
  横屏时全屏沉浸；进入全屏时宫格播放器自动释放，返回后再恢复，避免画面和声音重复
- 实时播放默认用 ijkplayer（RTSP/HEVC），出错时可在画面内切换到 Media3
- 云回看：设备与日期筛选、录像列表、AES 解密播放（PS 容器用 ijkplayer 播放）；
  点击录像进入独立播放页（非当前页覆盖层），带进度条、播放/暂停、点按隐藏顶栏和进度条，
  右上角按钮手动切换横竖屏（不随传感器自动旋转），并可「下载」当前录像
- 云回看多选下载：列表右上角「多选」或长按录像进入多选，可全选后批量下载到系统「下载/KanJia」，
  显示已下载进度，单条失败不影响其他录像
- 设备轮巡：至少 5 台、最多 100 台，4 宫格定时轮播
- 设置：实时/云回看硬解软解、隐私政策、服务协议、退出登录

## 构建

GitHub Actions 会自动构建 Debug 与 Release 签名 APK（见 `.github/workflows/build.yml`）：

- Debug artifact：`kanjia-compose-debug`
- Release artifact：`kanjia-compose-release`

签名：仓库 Secrets 中已配置固定的 `RELEASE_KEYSTORE_BASE64`、
`RELEASE_KEYSTORE_PASSWORD`、`RELEASE_KEY_PASSWORD`，Debug 与 Release 共用这把证书，
后续版本可直接覆盖安装。如果删除了这些 Secrets，构建会退回临时证书（此时覆盖安装前需先卸载旧版）。

产物：
- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`

## 说明

- 协议与加密参数来自原客户端逆向结果，接口地址为 `https://ehome.21cn.com`。
- 旧平台（platform=1）设备通过旧版 AES 协议获取设备、状态与云回看列表；
  实时取流仍优先走 `getDeviceMediaUrl`。
- 本项目为第三方重写版本，与天翼看家官方无隶属关系，仅用于学习交流。

## R8 精简

Release 构建已开启 R8 代码压缩（`isMinifyEnabled = true`）与资源精简（`isShrinkResources = true`），
混淆规则见 `app/proguard-rules.pro`，其中包含 kotlinx.serialization 的保留规则；
Debug 构建不开启，便于调试。若日志中出现找不到 serializer 或播放器相关类被裁剪，请在规则文件里补充 keep 后重新构建。

## ijkplayer 与体积

实时播放默认使用 ijkplayer（`gsyijkjava:1.0.0` + `gsyvideoplayer-arm64:15.0.0`，内嵌 FFmpeg 6.1.7），
与原 TV 客户端一致，能从 RTSP 码流中读取 SDP 未携带 `sprop-*` 的 H.265 参数集，
并保留 TCP → UDP 的自动重试。云回看录像同样是 ijkplayer 优先：云端录像多为
MPEG-PS 容器（H.264/H.265），Media3 的 PS 解析器只支持 MPEG-2 视频会报错；
Media3/ExoPlayer 仍然保留作手动备用，画面播放失败时可在「重新连接」旁切换。

为控制体积：

- 只保留 `arm64-v8a` 一个 ABI（`abiFilters`），不打包 x86/x86_64/armeabi-v7a；
- 原生库采用压缩打包（`useLegacyPackaging = true`），安装时解压；
- Release 继续开启 R8 与资源精简。

当前 Release APK 约 8.9 MB（完整包含 Media3 + ijkplayer），Debug 约 30.4 MB。

# 声明

此项目（iptv-compose）是个人为了兴趣而开发, 仅用于学习和测试，请于下载后24小时内删除。 所用API皆从官方网站收集, 不提供任何破解内容。