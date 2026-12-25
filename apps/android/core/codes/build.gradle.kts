plugins {
    alias(libs.plugins.scanova.android.library)
    alias(libs.plugins.scanova.android.compose)
}

android {
    namespace = "app.scanova.core.codes"
}

// Reading QR codes and barcodes with the camera (ML Kit's bundled model, offline):
// for pairing with a server and for the code reader on the Tools tab.
dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:designsystem"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.barcode.scanning)
}
