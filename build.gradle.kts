plugins {
    id("org.springframework.boot") version "4.2.1" apply false
}

subprojects {
    if (childProjects.isNotEmpty()) return@subprojects

    apply(plugin = "java")

    // :app:learning과 :context:learning처럼 이름이 같은 모듈의 좌표가 겹치지 않도록 상위 디렉터리를 그룹에 넣는다.
    group = if (parent == rootProject) "com.aitutor" else "com.aitutor.${parent!!.name}"
    version = "1.0.0"

    repositories {
        mavenCentral()
        exclusiveContent {
            forRepository { maven("https://releases.aspose.com/java/repo/") }
            filter { includeModule("com.aspose", "openize-heic") }
        }
    }

    extensions.configure<JavaPluginExtension> {
        toolchain { languageVersion = JavaLanguageVersion.of(25) }
    }

    dependencies {
        add("implementation", platform("org.springframework.boot:spring-boot-dependencies:4.2.1"))
        add("testImplementation", "org.springframework.boot:spring-boot-starter-test")
        add("testRuntimeOnly", "org.junit.platform:junit-platform-launcher")
    }

    tasks.withType<JavaCompile>().configureEach {
        options.compilerArgs.add("-parameters")
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
    }
}
