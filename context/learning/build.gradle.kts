plugins { java }

dependencies {
    implementation(project(":context:account"))
    implementation(project(":context:catalog"))
    implementation(project(":shared:persistence"))
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework:spring-core")
    implementation("org.springframework:spring-tx")
}
