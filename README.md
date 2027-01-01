# Seasons & Climate — GitHub build project

Target: Minecraft 1.21.1, Fabric, Java 21.

## Build with GitHub Actions

1. Create a new GitHub repository.
2. Upload the contents of this folder to the repository root (not the enclosing folder).
3. Open the **Actions** tab and allow workflows if GitHub asks.
4. Run **Build Fabric mod** with **Run workflow**, or push a commit.
5. Open the workflow run. Download the `seasons-climate-build` artifact.

## Mapping configuration

The supplied Java sources use Fabric **intermediary** names (`class_...`, `method_...`).
The Gradle build therefore deliberately uses:

`net.fabricmc:intermediary:1.21.1:v2`

Do not switch to Yarn or Mojang mappings without remapping the source code.

## Important

This project is assembled from the uploaded 0.4.1 source archive and a Gradle build configuration.
Compilation has not yet been confirmed. If the workflow fails, download or copy the complete log,
especially the first compiler error and the `Caused by` section, and share it for diagnosis.
