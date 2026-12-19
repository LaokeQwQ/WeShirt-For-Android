plugins {
    `java-gradle-plugin`
}

repositories {
    google()
    mavenCentral()
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    // Keep the application plugin and instrumentation API in one classloader.
    implementation("com.android.tools.build:gradle:9.5.3")
    val kotlinVersion = "2.4.21"
    implementation("org.jetbrains.kotlin:kotlin-gradle-plugin:$kotlinVersion")
    implementation("org.jetbrains.kotlin:compose-compiler-gradle-plugin:$kotlinVersion")
    implementation("org.ow2.asm:asm:9.11.1")
    implementation("org.ow2.asm:asm-tree:9.11.1")
    testImplementation("junit:junit:4.13.2")
    // Read the exact upstream bytes in regression tests; never load its Android classes.
    testRuntimeOnly("com.umeng.umsdk:umdid:1.1.0")
}

gradlePlugin {
    plugins {
        create("pushTls") {
            id = "com.laoke.weshirt.push-tls"
            implementationClass = "com.laoke.weshirt.buildlogic.PushTlsPlugin"
        }
    }
}

tasks.test {
    useJUnit()
    inputs.files("../gradle/wrapper/gradle-wrapper.properties", "../build.gradle.kts", "build.gradle.kts")
    // Gradle ProjectBuilder's in-process fixture needs access to ClassLoader on JDK 17+.
    jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED", "--add-opens=java.base/java.util=ALL-UNNAMED")
}
