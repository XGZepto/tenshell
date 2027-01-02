pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "tenshell"
include(":shell", ":recents", ":sizes", ":look", ":bar", ":pad", ":apps:music", ":apps:photos", ":tester")
