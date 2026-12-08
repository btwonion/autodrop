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

val isFabric = property("modstitch.platform") == "fabric-loom"
val loader = if (isFabric) "fabric" else "neoforge"

val beta: Int = property("mod.beta").toString().toInt()
val majorVersion: String = property("mod.major-version").toString()
val mcVersion = property("vers.mcVersion").toString()
version = "$majorVersion${if (beta != 0) "-beta$beta" else ""}-$mcVersion+$loader" // Pattern is '1.0.0-beta1-1.20.6-pre.2+fabric'
group = property("mod.group").toString()

val flk: String = "${libs.versions.fabric.language.kotlin.get()}${libs.versions.kotlin.get()}"
val fabricLoader = libs.versions.fabric.loader.get()
commonconf {
    minecraftVersion = mcVersion
    loaderVersion = if (isFabric) fabricLoader else property("vers.deps.fml").toString()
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
    fun dep(id: String) = property("vers.deps.$id").toString()

    if (isFabric) {
        implementation("net.fabricmc.fabric-api:fabric-api:${dep("fapi")}")
        implementation("net.fabricmc:fabric-language-kotlin:$flk")
        "com.terraformersmc:modmenu:${dep("modMenu")}".let {
            compileOnly(it)
            "localRuntime"(it)
        }
    } else {
        implementation("dev.nyon:KotlinLangForge:${libs.versions.klf.get()}-k${libs.versions.kotlin.get()}-${dep("klf")}+neoforge")
    }

    implementation(libs.konfig)
    ccJarInJar(libs.konfig)
}

tasks {
    processResources {
        val properties = mapOf(
            "mod_id" to "mod.id",
            "mod_name" to "mod.name",
            "mod_description" to "mod.description",
            "repo" to "mod.repo",
            "icon" to "mod.icon",
            "mc" to "vers.mcVersionRange",
            "fapi" to "vers.deps.fapi",
            "modmenu" to "vers.deps.modMenu"
        ).mapValues { (_, key) -> findProperty(key)?.toString().orEmpty() } + mapOf(
            "mod_version" to project.version.toString(),
            "fabric_loader" to fabricLoader,
            "flk" to flk
        )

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

val changelogText = buildString {
    append("# v${project.version}\n")
    if (beta != 0) appendLine("### As this is still a beta version, this version can contain bugs. Feel free to report ANY misbehaviours and errors!")
    rootDir.resolve("changelog.md").readText().also(::append)
}

val supportedMcVersions: List<String> =
    property("vers.supportedMcVersions").toString().split(',').map(String::trim).filter(String::isNotEmpty)

publishMods {
    displayName = "v${project.version}"
    file = tasks.jar.flatMap { it.archiveFile }
    changelog = changelogText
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
        repository = property("mod.repo").toString()
        accessToken = providers.environmentVariable("GITHUB_TOKEN")
        commitish = property("mod.main-branch").toString()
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
            artifactId = property("mod.name").toString()
            from(components["java"])
        }
    }
}
