import org.jetbrains.changelog.markdownToHTML
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.extensions.IntelliJPlatformExtension

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.changelog)
    alias(libs.plugins.platform)
}

group = "cn.enaium"
version = "1.0.0"

repositories {
    mavenCentral()
    intellijPlatform {
        releases()
        marketplace()
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        create(project.property("platformType").toString(), project.property("platformVersion").toString())
        testFramework(TestFrameworkType.Platform)
    }

    implementation(libs.tree.sitter.intellij.adaptor)
    implementation(libs.ktreesitter)

    // The published KMP JVM runtime metadata brings in all platform JNI artifacts.
    implementation(libs.treesitter.hexpat.kmp.jvm)

    testImplementation(libs.junit.jupiter)
    // IntelliJ's JUnit 5 launcher listener references JUnit 4 classes.
    testRuntimeOnly(libs.junit4)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test {
    useJUnitPlatform()
    systemProperty("java.awt.headless", "true")
}

tasks {
    patchPluginXml {
        sinceBuild.set(project.property("sinceBuild").toString())
        untilBuild.set(project.property("untilBuild").toString())
    }
}

configure<IntelliJPlatformExtension> {
    configure<IntelliJPlatformExtension.PluginConfiguration> {
        description = markdownToHTML(rootProject.file("description.md").readText())
        changeNotes = markdownToHTML(rootProject.file("changelog.md").readText())
    }
}

kotlin {
    jvmToolchain(17)
}
