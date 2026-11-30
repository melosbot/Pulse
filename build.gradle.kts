plugins {
    // AGP 9 / Kotlin 2.4 是 Miuix 0.9.5-rc02 的硬性下限：
    // 该库的 AAR 元数据要求 compileSdk 37.2，class 元数据为 Kotlin 2.4（见 ADR-006）。
    id("com.android.application") version "9.5.1" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.4.21" apply false
}
