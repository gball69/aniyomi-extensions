import io.github.secozzi.gradle.api.ContentWarning

plugins {
    alias(proj.plugins.extension)
}

extension {
    name = "Internet Archive"
    qname = "InternetArchive"
    versionCode = 1
    contentWarning = ContentWarning.SAFE
}
