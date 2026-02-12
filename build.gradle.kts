plugins {
    `java-library`
    `maven-publish`
    id("org.springframework.boot") version "3.2.2" apply false
    id("io.spring.dependency-management") version "1.1.4"
}

group = "com.insight"
version = "1.0.0-SNAPSHOT"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

repositories {
    mavenCentral()
}

dependencyManagement {
    imports {
        mavenBom(org.springframework.boot.gradle.plugin.SpringBootPlugin.BOM_COORDINATES)
    }
}

dependencies {
    // Spring Boot Core
    api("org.springframework.boot:spring-boot-starter")
    api("org.springframework.boot:spring-boot-starter-web")
    api("org.springframework.boot:spring-boot-starter-aop")
    compileOnly("org.springframework.boot:spring-boot-configuration-processor")

    // Spring Boot Freemarker
    implementation("org.springframework.boot:spring-boot-starter-freemarker")

    // MyBatis (Spring Boot Starter)
    compileOnly("org.mybatis.spring.boot:mybatis-spring-boot-starter:3.0.3")

    // Hibernate (Optional)
    compileOnly("org.hibernate.orm:hibernate-core:6.4.2.Final")

    // Spring Data MongoDB (Optional)
    compileOnly("org.springframework.boot:spring-boot-starter-data-mongodb")
    compileOnly("org.mongodb:mongodb-driver-core:5.0.1")

    // Redis / Lettuce (Optional)
    compileOnly("org.springframework.boot:spring-boot-starter-data-redis")
    compileOnly("io.lettuce:lettuce-core:6.2.7.RELEASE")

    // WebClient support (Optional)
    compileOnly("org.springframework.boot:spring-boot-starter-webflux")

    // Feign Client support (Optional)
    compileOnly("io.github.openfeign:feign-core:13.1")

    // Logging
    implementation("org.slf4j:slf4j-api")

    // JSON Processing
    implementation("com.fasterxml.jackson.core:jackson-databind")

    // Utilities
    implementation("com.google.guava:guava:33.0.0-jre")
    compileOnly("org.projectlombok:lombok:1.18.30")
    annotationProcessor("org.projectlombok:lombok:1.18.30")

    // Testing
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.mybatis.spring.boot:mybatis-spring-boot-starter-test:3.0.3")
    testImplementation("org.testcontainers:mongodb:1.19.3")
    testImplementation("org.testcontainers:junit-jupiter:1.19.3")
    testImplementation("com.h2database:h2")
}

tasks.withType<Test> {
    useJUnitPlatform()
}

tasks.withType<JavaCompile> {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
}

publishing {
    publications {
        create<MavenPublication>("mavenJava") {
            from(components["java"])

            pom {
                name.set("Story Trace Spring Boot Starter")
                description.set("Automatic HTTP request flow tracing and HTML story report generation for Spring Boot applications")
                url.set("https://github.com/yourcompany/story-trace-spring-boot-starter")

                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/licenses/MIT")
                    }
                }

                developers {
                    developer {
                        id.set("insight")
                        name.set("Insight Team")
                    }
                }
            }
        }
    }
}
