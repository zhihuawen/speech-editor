// Quiz Reader: reads the questions in a Google Doc aloud, one at a time, and the answer on request.
// ./gradlew :quiz-reader:run -> Quiz Reader from sources
// ./gradlew build            -> quiz-reader/build/libs/quiz-reader.jar
// ./gradlew :quiz-reader:appImage -> quiz-reader/build/app/Quiz Reader.app
plugins {
    application
}

dependencies {
    implementation(project(":speech"))
    implementation("org.apache.pdfbox:pdfbox:3.0.5") // reads the text of NSB question PDFs
}

application {
    mainClass.set("QuizReader")
    applicationDefaultJvmArgs = listOf("-Dapple.laf.useScreenMenuBar=true")
}

tasks.jar {
    archiveFileName.set("quiz-reader.jar")
    manifest { attributes("Main-Class" to "QuizReader") }
    // One self-contained jar for java -jar: the speech module goes in too.
    dependsOn(configurations.runtimeClasspath)
    from({ configurations.runtimeClasspath.get().map { zipTree(it) } })
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

// ./gradlew :quiz-reader:appImage -> quiz-reader/build/app/Quiz Reader.app (bundles its own Java runtime)
val appName = "Quiz Reader"
tasks.register<Exec>("appImage") {
    group = "distribution"
    description = "Builds build/app/$appName.app with jpackage (bundles its own runtime)."
    dependsOn(tasks.jar)
    val input = layout.buildDirectory.dir("jpackage-input")
    val dest = layout.buildDirectory.dir("app")
    doFirst {
        delete(input, dest.get().dir("$appName.app"))
        copy { from(tasks.jar); into(input) }
    }
    val javaHome = javaToolchains.launcherFor(java.toolchain).get().metadata.installationPath
    executable = javaHome.file("bin/jpackage").asFile.absolutePath
    args(
        "--type", "app-image", "--name", appName,
        "--dest", dest.get().asFile.absolutePath,
        "--input", input.get().asFile.absolutePath,
        "--main-jar", tasks.jar.get().archiveFileName.get(), "--main-class", "QuizReader",
        "--java-options", "-Dapple.laf.useScreenMenuBar=true",
    )
}
