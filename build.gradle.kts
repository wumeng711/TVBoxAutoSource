// 顶层构建文件：插件版本已在 settings.gradle.kts 的 plugins{} 中集中声明
// 此处只放全局配置，禁止再写 buildscript classpath（会与 plugins{} 冲突）
tasks.register("clean", Delete::class) {
    delete(rootProject.buildDir)
}
