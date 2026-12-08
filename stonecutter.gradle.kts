import groovy.json.JsonOutput
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Instant

plugins {
    id("dev.kikugie.stonecutter")
    alias(libs.plugins.mod.publish)
}
stonecutter active "26.3-fabric" /* [SC] DO NOT EDIT */

val modName = rootProject.name
val beta = property("mod.beta").toString().toInt()
val modVersion = property("mod.major-version").toString() + if (beta != 0) "-beta$beta" else ""
val slug = property("mod.slug").toString()
val repo = property("mod.repo").toString()
val mainBranch = property("mod.main-branch").toString()
val avatar = property("mod.icon-url").toString()
val color = property("mod.color").toString().toInt()
val loaderNames = mapOf("fabric" to "Fabric", "quilt" to "Quilt", "neoforge" to "NeoForge")
val loaders = property("mod.supported-loaders").toString().split(',').map(String::trim).map { loaderNames[it] ?: it }

tasks.register("postUpdate") {
    group = "publishing"
    description = "Announce the release on Discord"

    val webhookUrl = providers.environmentVariable("DISCORD_WEBHOOK")
    val roleId = providers.environmentVariable("DISCORD_ROLE_ID")
    val changelog = providers.fileContents(layout.projectDirectory.file("changelog.md")).asText
    val minecraftVersions = stonecutter.tree.nodes
        .flatMap { it.project.property("vers.supportedMcVersions").toString().split(',') }
        .map(String::trim).filter(String::isNotEmpty).distinct()

    doLast {
        fun field(name: String, value: String, inline: Boolean) =
            mapOf("name" to name, "value" to value, "inline" to inline)

        val payload = mapOf(
            "username" to "$modName Release Notifier",
            "avatar_url" to avatar,
            "content" to "<@&${roleId.get()}>",
            "embeds" to listOf(
                mapOf(
                    "title" to "v$modVersion of $modName released!",
                    "description" to "# Changelog\n${changelog.get()}",
                    "timestamp" to Instant.now().toString(),
                    "color" to color,
                    "fields" to listOf(
                        field("Supported versions", minecraftVersions.joinToString(), false),
                        field("Supported loaders", loaders.joinToString(), false),
                        field("Modrinth", "https://modrinth.com/mod/$slug", true),
                        field("CurseForge", "https://www.curseforge.com/minecraft/mc-mods/autodrop", true),
                        field("GitHub", "https://github.com/$repo", true)
                    )
                )
            )
        )

        val request = HttpRequest.newBuilder(URI.create(webhookUrl.get()))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(JsonOutput.toJson(payload)))
            .build()
        val response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())
        check(response.statusCode() in 200..299) {
            "Discord webhook answered ${response.statusCode()}: ${response.body()}"
        }
    }
}

publishMods {
    version = modVersion
    displayName = "v$modVersion"
    changelog = providers.fileContents(layout.projectDirectory.file("changelog.md")).asText.map { notes ->
        buildString {
            appendLine("# v$modVersion")
            if (beta != 0) appendLine(
                "### As this is still a beta version, this version can contain bugs. " +
                    "Feel free to report ANY misbehaviours and errors!"
            )
            append(notes)
        }
    }
    type = if (beta != 0) BETA else STABLE

    github {
        repository = repo
        accessToken = providers.environmentVariable("GITHUB_TOKEN")
        commitish = mainBranch
        allowEmptyFiles = true
    }
}
