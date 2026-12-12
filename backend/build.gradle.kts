plugins {
    kotlin("jvm") version "2.0.21"
    application
}

// The server code uses only the JDK + Kotlin stdlib (no frameworks). The only third-party jars are the optional JDBC drivers below.
repositories { mavenCentral() }

// JDBC drivers for the optional SQL database (DB_URL). They are only loaded when DB_URL points to them; the server code itself uses plain java.sql.
dependencies {
    runtimeOnly("org.postgresql:postgresql:42.7.4")
    runtimeOnly("org.mariadb.jdbc:mariadb-java-client:3.4.1")   // also works for MySQL
    runtimeOnly("org.xerial:sqlite-jdbc:3.46.1.3")
}
kotlin { jvmToolchain(21) }

application { mainClass.set("gateway.MainKt") }

// Self-contained runnable jar:  gradle fatJar  ->  build/libs/gateway-backend.jar  ->  java -jar build/libs/gateway-backend.jar
tasks.register<Jar>("fatJar") {
    archiveFileName.set("gateway-backend.jar")
    manifest { attributes["Main-Class"] = "gateway.MainKt" }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA")   // signature files of merged jars would make the fat jar invalid
    from(sourceSets.main.get().output)
    from({ configurations.runtimeClasspath.get().filter { it.name.endsWith("jar") }.map { zipTree(it) } })
}

// End-to-end tests (starts the real server on a random port):  gradle integrationTest
tasks.register<JavaExec>("integrationTest") {
    group = "verification"
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("IntegrationTestKt")
    dependsOn("testClasses")
}
tasks.named("check") { dependsOn("integrationTest") }
