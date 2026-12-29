# TVBoxAutoSource —— 双端“自动搜寻接口”App 源码

- `core`：纯 Kotlin JVM 搜寻引擎（抓取种子 → 解析候选 → 校验有效性 → 评分 → 保留10个 → 生成配置）
- `app-mobile`：安卓手机端（Android 7.0+/API 24，Material 界面）
- `app-tv`：安卓电视端（Android 7.0+/API 24，Leanback 遥控器界面）

## 构建
1. 安装 Android Studio (JDK 11+) 与 Android SDK 34
2. 打开本目录，等待 Gradle 同步
3. 手机版：`./gradlew :app-mobile:assembleDebug`
   电视版：`./gradlew :app-tv:assembleDebug`
4. APK 在 `app-mobile/build/outputs/apk/debug/` 与 `app-tv/build/outputs/apk/debug/`

## 功能
- “后台自动搜寻”按钮：前台服务 + 通知进度，完成后写入配置
- “立即搜寻”：前台显示进度与结果列表
- 仅本年度过滤：按 备注/名称/URL 中是否含当年年份判断
- 保留策略：多仓接口、直播源各上限5个，不足由另一类补齐，共10个
- 导出配置：`autoApis`（多仓）、`lives`（直播）、`autoMeta`

## 自定义种子源
在“种子仓库” `SeedRepository.kt` 中增删；运行时也可通过引擎 `addCustomSeed` 添加。

## 在 TVBox 中使用
将导出的配置 JSON 作为订阅地址或本地导入；或把 `lives`/接口复制到 TVBox 配置中。

## 说明与限制
- “全网搜寻”通过内置社区公开聚合仓库 + 索引页扩展，非搜索引擎全量爬取
- 年份过滤依赖接口标注，可能误筛未标注年份的新接口
- 本项目不含任何影视资源，仅做接口可达性与格式校验
