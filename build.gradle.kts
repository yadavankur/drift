buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        // Screenshot rendering for the README (tests only; not part of the app).
        classpath("app.cash.paparazzi:paparazzi-gradle-plugin:1.3.5")
    }
}

plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.20" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20" apply false
}

// Paparazzi needs Guava's standard-JVM variant in tests (documented workaround).
subprojects {
    plugins.withId("app.cash.paparazzi") {
        afterEvaluate {
            dependencies.constraints {
                add("testImplementation", "com.google.guava:guava") {
                    attributes {
                        attribute(
                            TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                            objects.named(TargetJvmEnvironment::class.java, TargetJvmEnvironment.STANDARD_JVM),
                        )
                    }
                    because("LayoutLib and sdk-common depend on Guava's -jre published variant.")
                }
            }
        }
    }
}
