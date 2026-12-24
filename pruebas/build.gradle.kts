plugins { id("org.jetbrains.kotlin.jvm") }

java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api(project(":core"))
    api(project(":editor-textures"))
    api(project(":editor-objects"))
    api(project(":editor-collision"))
    api(project(":editor-map"))
    api(project(":importers"))
    api(project(":conversion"))
    api(project(":exporters"))
    api(project(":projects"))
    testImplementation("junit:junit:4.13.2")
}

// Regenera los proyectos de ejemplo: ./gradlew :pruebas:ejemplos
tasks.register<JavaExec>("ejemplos") {
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.mapcreator.ejemplos.Ejemplos")
    args(rootProject.file("ejemplos").path, rootProject.file("app/src/main/assets/ejemplos").path)
}
