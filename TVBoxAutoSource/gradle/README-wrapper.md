## 关于 Gradle Wrapper
本仓库未内置 `gradlew` / `gradle-wrapper.jar` 二进制文件。
- 云端出包：直接用 .github/workflows/build-apk.yml（已用 setup-gradle 提供 gradle 7.5），无需 wrapper。
- 本地出包：用 Android Studio 打开本目录，首次会自动生成 wrapper；或本机装 gradle 7.5 后执行 `gradle wrapper`。
