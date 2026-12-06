package constants

import com.android.build.api.dsl.ManagedDevices

object ManagedDevices {
    fun ManagedDevices.pixel6() {
        localDevices.register("pixel6Api35") {
            device = "Pixel 6"
            apiLevel = 35
            systemImageSource = "google-atd"
            testedAbi = "x86_64"
        }
    }
}
