# R8 rules for KubeDroid.
# Compose, DataStore and the platform ship consumer rules; nothing reflective is used yet,
# so there are no project-specific keeps. When kotlinx-serialization or OkHttp land
# (milestones M3/M4) their standard rules go here.
-keepattributes SourceFile,LineNumberTable
