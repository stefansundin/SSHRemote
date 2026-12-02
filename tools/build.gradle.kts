plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

application {
    mainClass.set("com.stefansundin.sshremote.tools.ReorderStringsKt")
}
