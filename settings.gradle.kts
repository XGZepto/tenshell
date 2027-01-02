pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "tenshell"
include(":shell", ":recents", ":sizes", ":look", ":bar", ":pad", ":apps:files", ":apps:music", ":apps:permissions", ":apps:recorder", ":tester")
