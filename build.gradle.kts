@file:Suppress("SpellCheckingInspection", "UnstableApiUsage")

import net.fabricmc.loom.api.LoomGradleExtensionAPI
import net.neoforged.moddevgradle.dsl.ModDevExtension
import org.slf4j.event.Level

plugins {
    alias(libs.plugins.kotlin)
    alias(libs.plugins.kotlinx.serialization)

    alias(libs.plugins.loom) apply false
    alias(libs.plugins.moddev) apply false
    alias(libs.plugins.mtk.propapply)
    alias(libs.plugins.mtk.commonconf)

    alias(libs.plugins.mod.publish)

    `maven-publish`
}

fun prop(name: String): String = property(name).toString()

val isFabric = prop("modstitch.platform") == "fabric-loom"
val loader = if (isFabric) "fabric" else "neoforge"

val beta: Int = prop("mod.beta").toInt()
val majorVersion: String = prop("mod.major-version")
val mcVersion = prop("vers.mcVersion")
// Pattern is '1.0.0-beta1-1.20.6-pre.2+fabric'
version = "$majorVersion${if (beta != 0) "-beta$beta" else ""}-$mcVersion+$loader"
group = prop("mod.group")

val flk: String = "${libs.versions.fabric.language.kotlin.get()}${libs.versions.kotlin.get()}"
val fabricLoader = libs.versions.fabric.loader.get()
commonconf {
    minecraftVersion = mcVersion
    loaderVersion = if (isFabric) fabricLoader else prop("vers.deps.fml")
}

if (isFabric) extensions.configure<LoomGradleExtensionAPI> {
    runConfigs.all { generateRunConfig.set(false) }
} else extensions.configure<ModDevExtension> {
    runs.register("mainClient") {
        client()
        gameDirectory = layout.projectDirectory.dir("../../run")
        environment("WAYLAND_DISPLAY", "")
        environment("XDG_SESSION_TYPE", "x11")
        logLevel = Level.DEBUG
    }
    mods.register("main") { sourceSet(sourceSets.main.get()) }
}

kotlin {
    jvmToolchain(25)
}

java {
    withSourcesJar()
}

base {
    archivesName = rootProject.name
}

stonecutter {
    constants.match(loader, "fabric", "neoforge")
}

repositories {
    mavenCentral()
    maven("https://maven.terraformersmc.com")
    maven("https://repo.nyon.dev/releases")
    // Has to be removed when NeoForge 26.2 is stable
    maven("https://prmaven.neoforged.net/NeoForge/pr3198") {
        content {
            includeModule("net.neoforged", "neoforge")
        }
    }
}

dependencies {
    if (isFabric) {
        implementation("net.fabricmc.fabric-api:fabric-api:${prop("vers.deps.fapi")}")
        implementation("net.fabricmc:fabric-language-kotlin:$flk")
        "com.terraformersmc:modmenu:${prop("vers.deps.modMenu")}".let {
            compileOnly(it)
            "localRuntime"(it)
        }
    } else {
        val klf = "${libs.versions.klf.get()}-k${libs.versions.kotlin.get()}-${prop("vers.deps.klf")}"
        implementation("dev.nyon:KotlinLangForge:$klf+neoforge")
    }

    implementation(libs.konfig)
    ccJarInJar(libs.konfig)
}

tasks {
    processResources {
        val properties = buildMap {
            put("mod_id", prop("mod.id"))
            put("mod_name", prop("mod.name"))
            put("mod_description", prop("mod.description"))
            put("mod_version", project.version.toString())
            put("repo", prop("mod.repo"))
            put("icon", prop("mod.icon"))
            put("mc", prop("vers.mcVersionRange"))
            if (isFabric) {
                put("fabric_loader", fabricLoader)
                put("flk", flk)
                put("fapi", prop("vers.deps.fapi"))
                put("modmenu", prop("vers.deps.modMenu"))
            }
        }

        inputs.properties(properties)
        exclude(if (isFabric) "META-INF/neoforge.mods.toml" else "fabric.mod.json")
        filesMatching(listOf("fabric.mod.json", "META-INF/neoforge.mods.toml")) { expand(properties) }
    }

    register("releaseMod") {
        description = "Release mod to GitHub, Modrinth, CurseForge and Maven"
        group = "publishing"

        dependsOn("publishMods")
        dependsOn("publish")
    }
}

val supportedMcVersions: List<String> =
    prop("vers.supportedMcVersions").split(',').map(String::trim).filter(String::isNotEmpty)

publishMods {
    displayName = "v${project.version}"
    file = tasks.jar.flatMap { it.archiveFile }
    changelog = providers.fileContents(layout.settingsDirectory.file("changelog.md")).asText.map { notes ->
        buildString {
            appendLine("# v${project.version}")
            if (beta != 0) appendLine(
                "### As this is still a beta version, this version can contain bugs. " +
                    "Feel free to report ANY misbehaviours and errors!"
            )
            append(notes)
        }
    }
    type = if (beta != 0) BETA else STABLE
    if (isFabric) modLoaders.addAll("fabric", "quilt") else modLoaders.add("neoforge")

    modrinth {
        projectId = "lg17V3i3"
        accessToken = providers.environmentVariable("MODRINTH_API_KEY")
        minecraftVersions.addAll(supportedMcVersions)

        if (isFabric) {
            requires { slug = "fabric-api" }
            requires { slug = "fabric-language-kotlin" }
            optional { slug = "modmenu" }
        } else {
            requires { slug = "kotlin-lang-forge" }
        }
    }

    curseforge {
        projectId = "1244691"
        accessToken = providers.environmentVariable("CURSEFORGE_API_KEY")
        clientRequired = true
        serverRequired = false
        minecraftVersions.addAll(supportedMcVersions.filterNot { '-' in it })

        if (isFabric) {
            requires { slug = "fabric-api" }
            requires { slug = "fabric-language-kotlin" }
            optional { slug = "modmenu" }
        } else {
            requires { slug = "kotlinlangforge" }
        }
    }

    github {
        repository = prop("mod.repo")
        accessToken = providers.environmentVariable("GITHUB_TOKEN")
        commitish = prop("mod.main-branch")
    }
}

publishing {
    repositories {
        maven {
            name = "nyon"
            url = uri("https://repo.nyon.dev/releases")
            credentials {
                username = providers.environmentVariable("NYON_USERNAME").orNull
                password = providers.environmentVariable("NYON_PASSWORD").orNull
            }
        }
    }
    publications {
        create<MavenPublication>("maven") {
            artifactId = prop("mod.name")
            from(components["java"])
        }
    }
}
