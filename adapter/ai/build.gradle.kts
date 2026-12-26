plugins { java }

dependencies {
    implementation(project(":context:learning"))
    implementation(platform("org.springframework.ai:spring-ai-bom:2.1.0"))
    implementation("org.springframework.ai:spring-ai-starter-model-openai")
}
