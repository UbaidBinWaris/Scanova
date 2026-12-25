plugins {
    alias(libs.plugins.scanova.android.feature)
}

android {
    namespace = "app.scanova.feature.tools"
}

dependencies {
    // The camera of the code reader, shared with pairing.
    implementation(project(":core:codes"))
}
