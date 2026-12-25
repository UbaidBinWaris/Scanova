plugins {
    alias(libs.plugins.scanova.android.feature)
}

android {
    namespace = "app.scanova.feature.pairing"
}

dependencies {
    // The QR camera, shared with the code reader on the Tools tab.
    implementation(project(":core:codes"))
}
