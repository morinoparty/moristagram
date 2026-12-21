/*
 * Written in 2026 by Nikomaru <nikomaru@nikomaru.dev>
 *
 * To the extent possible under law, the author(s) have dedicated all copyright and related and neighboring rights to this software to the public domain worldwide.This software is distributed without any warranty.
 *
 * You should have received a copy of the CC0 Public Domain Dedication along with this software.
 * If not, see <http://creativecommons.org/publicdomain/zero/1.0/>.
 */

import java.security.MessageDigest
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import run.endive.build.time.compiler.Config
import run.endive.build.time.compiler.Generator
import run.endive.compiler.InterpreterFallback

buildscript {
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        mavenCentral()
    }
    dependencies {
        classpath(libs.endive.build.time.compiler)
    }
}

plugins {
    alias(libs.plugins.fabric.loom)
    alias(libs.plugins.spotless)
}

group = "party.morino"
base { archivesName = "moristagram" }
java { toolchain.languageVersion = JavaLanguageVersion.of(25) }

repositories {
    exclusiveContent {
        forRepository { maven("https://api.modrinth.com/maven") }
        filter { includeGroup("maven.modrinth") }
    }
    // npm の @jsquash/avif。avif_enc.wasm だけを使う
    exclusiveContent {
        forRepository {
            ivy("https://registry.npmjs.org/") {
                patternLayout { artifact("@[organisation]/[module]/-/[module]-[revision].[ext]") }
                metadataSources { artifact() }
            }
        }
        filter { includeGroup("jsquash") }
    }
    maven("https://maven-central.storage-download.googleapis.com/maven2/")
    mavenCentral()
}

val jsquash = configurations.create("jsquash") { isCanBeConsumed = false }

dependencies {
    minecraft(libs.minecraft)
    implementation(libs.fabric.loader)
    implementation(libs.fabric.api)
    // Iris は任意。入っているときだけ IrisShaders から呼ぶ
    compileOnly(libs.iris)

    // include は推移的な依存を入れないので、実行時に要るものをすべて書く
    implementation(libs.endive.runtime)
    implementation(libs.endive.wasm)
    implementation(libs.blurhash)
    implementation(libs.qrcodegen)
    include(libs.endive.runtime)
    include(libs.endive.wasm)
    include(libs.blurhash)
    include(libs.qrcodegen)

    jsquash(variantOf(libs.jsquash.avif) { artifactType("tgz") })

    testImplementation(libs.junit.jupiter)
    testImplementation(libs.zxing.core)
    testRuntimeOnly(libs.junit.platform.launcher)
}

/** npm の tarball から avif_enc.wasm を取り出し、JVM のクラスに変換する。 */
@CacheableTask
abstract class CompileAvifEncoder : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val tarball: ConfigurableFileCollection

    @get:Input
    abstract val sha256: Property<String>

    @get:OutputDirectory
    abstract val classesDir: DirectoryProperty

    @get:OutputDirectory
    abstract val sourcesDir: DirectoryProperty

    @get:OutputDirectory
    abstract val resourcesDir: DirectoryProperty

    @get:Inject
    abstract val archives: ArchiveOperations

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun compile() {
        val archive = tarball.singleFile
        val actual = MessageDigest.getInstance("SHA-256").digest(archive.readBytes()).toHexString()
        check(actual == sha256.get()) { "${archive.name}: expected SHA-256 ${sha256.get()} but was $actual" }

        files.delete { delete(classesDir, sourcesDir, resourcesDir) }
        val wasm = archives.tarTree(archives.gzip(archive)).matching { include("package/codec/enc/avif_enc.wasm") }.singleFile
        val generator = Generator(
            Config.builder()
                .withWasmFile(wasm.toPath())
                .withName("party.morino.moristagram.image.wasm.AvifEnc")
                .withTargetClassFolder(classesDir.get().asFile.toPath())
                .withTargetSourceFolder(sourcesDir.get().asFile.toPath())
                .withTargetWasmFolder(resourcesDir.get().asFile.toPath())
                // インタプリタで動く関数が残ると極端に遅くなるので、変換できなければビルドを失敗させる
                .withInterpreterFallback(InterpreterFallback.FAIL)
                // libaom の関数は大きく、分割しないと JIT コンパイルの対象にならない
                .withMethodSplitting(true)
                .build(),
        )
        generator.generateMetaWasm(generator.generateResources())
        generator.generateSources()
    }
}

val compileAvifEncoder = tasks.register<CompileAvifEncoder>("compileAvifEncoder") {
    tarball.from(jsquash)
    sha256 = "b6c6204b63f9cb17aac7d6ee92b8a4aeba2403dccd49ffc9a93b778923049b5b"
    classesDir = layout.buildDirectory.dir("generated/avif-encoder/classes")
    sourcesDir = layout.buildDirectory.dir("generated/avif-encoder/sources")
    resourcesDir = layout.buildDirectory.dir("generated/avif-encoder/resources")
}

sourceSets.main {
    val classes = files(compileAvifEncoder.flatMap { it.classesDir })
    java.srcDir(compileAvifEncoder.flatMap { it.sourcesDir })
    resources.srcDir(compileAvifEncoder.flatMap { it.resourcesDir })
    compileClasspath += classes
    output.dir(classes)
}

fabricApi.configureTests {
    createSourceSet = true
    modId = "moristagram-gametest"
    // サーバー側の gametest は無い。有効にすると check がサーバーを起動する
    enableGameTests = false
}

dependencies {
    // configureTests が作る構成なので、その後に書く。画面に出た QR コードを、スクリーンショットから読み取る
    "gametestImplementation"(libs.zxing.core)
}

tasks {
    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
    }
    processResources {
        val version = project.version.toString()
        inputs.property("version", version)
        filesMatching("fabric.mod.json") { expand("version" to version) }
    }
    jar {
        from("THIRD_PARTY_NOTICES.txt") { into("META-INF") }
    }
    // gametest は CI で動かさないが、コンパイルだけは確かめる
    check { dependsOn(named("compileGametestJava")) }
    test {
        useJUnitPlatform()
        // ログや画像をリポジトリの直下に出さない
        workingDir = temporaryDir
        testLogging {
            events("passed", "skipped", "failed")
            exceptionFormat = TestExceptionFormat.FULL
        }
    }
}

spotless {
    // テンプレートと同じく、ビルドは失敗させない。`./gradlew spotlessApply` で付ける
    isEnforceCheck = false
    val licenseHeader = file("config/spotless/license-header.kt")
    java {
        target("src/**/*.java")
        licenseHeaderFile(licenseHeader).updateYearWithLatest(true)
    }
    kotlinGradle {
        target("*.gradle.kts")
        licenseHeaderFile(licenseHeader, "(import|plugins|pluginManagement)").updateYearWithLatest(true)
    }
}
