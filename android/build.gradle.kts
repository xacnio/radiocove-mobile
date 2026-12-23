plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}

// versionName from version.properties; the code leaves 90 steps below each release: 1.2.3 -> 1_020_390.
val radiocoveVersionName: String = java.util.Properties().run {
    rootDir.resolve("version.properties").reader().use { load(it) }
    getProperty("versionName")?.trim().orEmpty()
}
val radiocoveVersionCode: Int = run {
    val (major, minor, patch) = Regex("""(\d+)\.(\d+)\.(\d+)""").matchEntire(radiocoveVersionName)?.destructured?.toList()?.map { it.toInt() }
        ?: error("version.properties: versionName must be MAJOR.MINOR.PATCH")
    major * 1_000_000 + minor * 10_000 + patch * 100 + 90
}
extra["radiocoveVersionName"] = radiocoveVersionName
extra["radiocoveVersionCode"] = radiocoveVersionCode
