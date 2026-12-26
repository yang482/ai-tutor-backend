plugins { java }

dependencies {
    implementation(project(":context:account"))
    implementation(project(":shared:persistence"))
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
}
