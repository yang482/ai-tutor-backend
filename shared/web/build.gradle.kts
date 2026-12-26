plugins { java }

dependencies {
    implementation(project(":context:account"))
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.springframework.data:spring-data-commons")
    // AccountService의 트랜잭션 애너테이션 값을 컴파일러가 읽을 수 있게 한다.
    compileOnly("org.springframework:spring-tx")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
}
