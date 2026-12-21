pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "RearDeck"
include(":app")
include(":rear-kit")
include(":sample")
project(":sample").projectDir = file("rear-kit/sample")
