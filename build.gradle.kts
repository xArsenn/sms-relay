plugins {
    id("com.android.application") version "9.5.3" apply false
    // AGP 9 使用内置 Kotlin；Compose 编译器插件同时把内置 KGP 对齐到 2.5.0
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
    id("com.google.devtools.ksp") version "2.3.16" apply false
}
