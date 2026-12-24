pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "PS1-PS2-Map-Creator"

// Módulos sin dependencia de Android: se pueden probar en cualquier computadora.
include(":core", ":editor-textures", ":editor-objects", ":editor-collision", ":editor-map", ":importers", ":conversion", ":exporters", ":projects", ":pruebas")
// Módulos Android.
include(":render2d", ":render3d", ":ui", ":app")
