import java.net.URI
import java.net.HttpURLConnection
import java.util.Properties
import java.util.UUID
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.StringWriter
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.DirectoryNotEmptyException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes

enum class IconPackState { ABSENT, VALID, INVALID }
enum class TxKind { BUILD_OUTPUT, PERSISTENT_FALLBACK }
enum class TxPhase { PREPARING, BACKING_UP, INSTALLING, VALIDATING_INSTALL, COMMITTED, ROLLING_BACK, ROLLED_BACK }
enum class BackupMoveState { NONE, INTENDED, COMPLETED, RESTORE_INTENDED, RESTORED }
enum class InstallMoveState { NONE, INTENDED, COMPLETED, FAILED_MOVE_INTENDED, MOVED_TO_FAILED }
enum class TxOutcome { COMMITTED, REJECTED_INVALID_EXISTING, REJECTED_INVALID_STAGING, ROLLED_BACK }

data class TxTargetSpec(
    val key: String,
    val liveDir: Path,
    val validateDir: (File) -> Boolean
)

data class TxTargetJournal(
    val key: String,
    val livePath: Path,
    val originalState: IconPackState,
    val backupState: BackupMoveState,
    val installState: InstallMoveState
)

data class TxJournal(
    val txId: String,
    val kind: TxKind,
    val phase: TxPhase,
    val txDir: Path,
    val targets: Map<String, TxTargetJournal>
)

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("com.google.gms.google-services")
}

android {
    namespace = "com.gesuling.zink"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.gesuling.zink"
        minSdk = 26
        targetSdk = 37
        versionCode = 7
        versionName = "1.0.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    sourceSets {
        getByName("main") {
            res.srcDir(file("build/generated/res/zinkIconPack/res"))
            assets.srcDir(file("build/generated/assets/zinkIconPack/assets"))
        }
    }

    signingConfigs {
        create("release") {
            val keystorePropertiesFile = rootProject.file("keystore.properties")
            if (!keystorePropertiesFile.exists()) {
                throw GradleException("keystore.properties not found in project root directory.")
            }
            val properties = Properties()
            properties.load(keystorePropertiesFile.inputStream())

            val storeFilePath = properties.getProperty("storeFile")
                ?: throw GradleException("Property 'storeFile' not found in keystore.properties")
            val storePass = properties.getProperty("storePassword")
                ?: throw GradleException("Property 'storePassword' not found in keystore.properties")
            val alias = properties.getProperty("keyAlias")
                ?: throw GradleException("Property 'keyAlias' not found in keystore.properties")
            val pass = properties.getProperty("keyPassword")
                ?: throw GradleException("Property 'keyPassword' not found in keystore.properties")

            storeFile = file(storeFilePath)
            storePassword = storePass
            keyAlias = alias
            keyPassword = pass
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-firestore")
    implementation(libs.coilCompose)
    implementation(libs.kotlinxCoroutinesPlayServices)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.composeMaterialIconsExtended)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.work:work-runtime-ktx:2.9.0")
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}

val generateZinkIconPack = tasks.register("generateZinkIconPack") {
    group = "zink"
    description = "Downloads published Firestore icons and generates launcher-compatible XML and PNG drawables."
    outputs.upToDateWhen { false }
    notCompatibleWithConfigurationCache("Generates remote icon pack drawables dynamically")

    val outputResDir = layout.buildDirectory.dir("generated/res/zinkIconPack/res").get().asFile
    val outputAssetsDir = layout.buildDirectory.dir("generated/assets/zinkIconPack/assets").get().asFile
    outputs.dir(outputResDir)
    outputs.dir(outputAssetsDir)

    doLast {
        logger.lifecycle("Running ZINK Icon Pack Generator...")
        val tempResDir = layout.buildDirectory.dir("generated/res/zinkIconPack_temp/res").get().asFile
        val tempAssetsDir = layout.buildDirectory.dir("generated/assets/zinkIconPack_temp/assets").get().asFile

        val fallbackDir = File(rootProject.projectDir, ".icon_pack_fallback")
        val fallbackResDir = File(fallbackDir, "res")
        val fallbackAssetsDir = File(fallbackDir, "assets")

        val tempDrawableNodpiDir = File(tempResDir, "drawable-nodpi")
        val tempXmlDir = File(tempResDir, "xml")

        tempResDir.deleteRecursively()
        tempAssetsDir.deleteRecursively()
        tempDrawableNodpiDir.mkdirs()
        tempXmlDir.mkdirs()
        tempAssetsDir.mkdirs()

        fun validateResDir(resDir: File): Boolean {
            val xmlDir = File(resDir, "xml")
            val nodpiDir = File(resDir, "drawable-nodpi")
            val appfilter = File(xmlDir, "appfilter.xml")
            val drawable = File(xmlDir, "drawable.xml")
            val theme = File(xmlDir, "theme_resources.xml")
            return resDir.exists() && appfilter.exists() && appfilter.length() > 0 &&
                    drawable.exists() && drawable.length() > 0 &&
                    theme.exists() && theme.length() > 0 &&
                    nodpiDir.exists() && (nodpiDir.listFiles()?.isNotEmpty() == true)
        }

        fun validateAssetsDir(assetsDir: File): Boolean {
            val assetAppfilter = File(assetsDir, "appfilter.xml")
            val assetDrawable = File(assetsDir, "drawable.xml")
            return assetsDir.exists() && assetAppfilter.exists() && assetAppfilter.length() > 0 &&
                    assetDrawable.exists() && assetDrawable.length() > 0
        }

        fun validatePack(resDir: File, assetsDir: File? = null): Boolean {
            try {
                if (!validateResDir(resDir)) {
                    return false
                }
                if (assetsDir != null && !validateAssetsDir(assetsDir)) {
                    return false
                }

                val xmlDir = File(resDir, "xml")
                val nodpiDir = File(resDir, "drawable-nodpi")
                val appfilter = File(xmlDir, "appfilter.xml")
                val drawable = File(xmlDir, "drawable.xml")
                val theme = File(xmlDir, "theme_resources.xml")

                val dbf = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
                    isNamespaceAware = true
                    try {
                        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                        setFeature("http://xml.org/sax/features/external-general-entities", false)
                        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                        setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                        setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "")
                        setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
                    } catch (e: Exception) {
                        throw GradleException("Mandatory secure XML parser features could not be enabled: ${e.message}")
                    }
                }
                val db = dbf.newDocumentBuilder()
                try {
                    db.parse(appfilter)
                    db.parse(drawable)
                    db.parse(theme)
                } catch (e: Exception) {
                    logger.error("Generated XML validation failed (malformed XML): ${e.message}")
                    return false
                }

                if (assetsDir != null) {
                    val assetAppfilter = File(assetsDir, "appfilter.xml")
                    val assetDrawable = File(assetsDir, "drawable.xml")
                    try {
                        db.parse(assetAppfilter)
                        db.parse(assetDrawable)
                    } catch (e: Exception) {
                        logger.error("Asset XML validation failed: ${e.message}")
                        return false
                    }
                }

                val imageFiles = nodpiDir.listFiles()?.associateBy { it.nameWithoutExtension.lowercase() } ?: return false
                if (imageFiles.isEmpty()) return false

                for ((_, imgFile) in imageFiles) {
                    if (!imgFile.exists() || imgFile.length() <= 0 || imgFile.length() > 15 * 1024 * 1024) return false
                    val bufferedImage = try {
                        javax.imageio.ImageIO.read(imgFile)
                    } catch (_: Exception) {
                        null
                    }
                    if (bufferedImage == null || bufferedImage.width <= 0 || bufferedImage.height <= 0) {
                        return false
                    }
                }

                val appfilterText = appfilter.readText()
                val drawableText = drawable.readText()
                val themeText = theme.readText()

                val drawableRefs = Regex("drawable=\"([^\"]+)\"").findAll(appfilterText).map { it.groupValues[1].lowercase() }.toSet()
                val drawableItemRefs = Regex("drawable=\"([^\"]+)\"").findAll(drawableText).map { it.groupValues[1].lowercase() }.toSet()
                val themeItemRefs = Regex("drawable=\"([^\"]+)\"").findAll(themeText).map { it.groupValues[1].lowercase() }.toSet()

                for (ref in drawableRefs + drawableItemRefs + themeItemRefs) {
                    if (!imageFiles.containsKey(ref)) {
                        return false
                    }
                }
                return true
            } catch (e: Exception) {
                logger.error("Pack validation exception: ${e.message}")
                return false
            }
        }

        fun normalizePath(path: Path): Path = path.toAbsolutePath().normalize()

        fun requireContainedPath(path: Path, root: Path, label: String): Path {
            val normRoot = normalizePath(root)
            val normPath = normalizePath(path)
            if (!normPath.startsWith(normRoot)) {
                throw GradleException("Refusing $label outside expected root ($normRoot): $normPath")
            }
            if (Files.isSymbolicLink(normPath)) {
                throw GradleException("Refusing symbolic link for $label: $normPath")
            }
            return normPath
        }

        fun isSameFileStore(pathA: Path, pathB: Path): Boolean {
            return try {
                Files.getFileStore(pathA) == Files.getFileStore(pathB)
            } catch (_: Exception) {
                false
            }
        }

        fun copyDirectoryTree(source: Path, target: Path) {
            val normSource = normalizePath(source)
            val normTarget = normalizePath(target)
            if (!Files.exists(normSource, LinkOption.NOFOLLOW_LINKS) ||
                !Files.isDirectory(normSource, LinkOption.NOFOLLOW_LINKS) ||
                Files.isSymbolicLink(normSource)
            ) {
                throw GradleException("Source directory does not exist or is not a real directory: $normSource")
            }
            if (Files.exists(normTarget, LinkOption.NOFOLLOW_LINKS)) {
                throw GradleException("Refusing to copy into existing destination: $normTarget")
            }
            Files.walkFileTree(normSource, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (Files.isSymbolicLink(dir)) {
                        throw GradleException("Refusing to copy symbolic link directory: $dir")
                    }
                    val rel = normSource.relativize(dir)
                    val dstDir = normTarget.resolve(rel).normalize()
                    if (!dstDir.startsWith(normTarget)) {
                        throw GradleException("Path traversal detected while copying directory: $dstDir")
                    }
                    Files.createDirectories(dstDir)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (Files.isSymbolicLink(file)) {
                        throw GradleException("Refusing to copy symbolic link file: $file")
                    }
                    val rel = normSource.relativize(file)
                    val dstFile = normTarget.resolve(rel).normalize()
                    if (!dstFile.startsWith(normTarget)) {
                        throw GradleException("Path traversal detected while copying file: $dstFile")
                    }
                    Files.copy(file, dstFile, StandardCopyOption.COPY_ATTRIBUTES)
                    return FileVisitResult.CONTINUE
                }
            })
        }

        fun deleteDirectoryTree(target: Path, allowedRoot: Path) {
            val normRoot = normalizePath(allowedRoot)
            val normTarget = normalizePath(target)
            if (normTarget == normRoot || !normTarget.startsWith(normRoot)) {
                throw GradleException("Refusing to delete path outside allowed root ($normRoot): $normTarget")
            }
            if (!Files.exists(normTarget, LinkOption.NOFOLLOW_LINKS)) {
                return
            }
            Files.walkFileTree(normTarget, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (Files.isSymbolicLink(dir)) {
                        throw GradleException("Refusing to traverse symbolic link during cleanup: $dir")
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (Files.isSymbolicLink(file)) {
                        throw GradleException("Refusing to delete symbolic link during cleanup: $file")
                    }
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    if (exc != null) throw exc
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            })
        }

        fun safeMoveDirectory(
            source: Path,
            target: Path,
            verifyCopiedTarget: ((Path) -> Boolean)? = null
        ) {
            val normSource = normalizePath(source)
            val normTarget = normalizePath(target)
            if (!Files.exists(normSource, LinkOption.NOFOLLOW_LINKS) ||
                !Files.isDirectory(normSource, LinkOption.NOFOLLOW_LINKS) ||
                Files.isSymbolicLink(normSource)
            ) {
                throw GradleException("Move source does not exist or is not a real directory: $normSource")
            }
            if (Files.exists(normTarget, LinkOption.NOFOLLOW_LINKS)) {
                throw GradleException("Refusing to silently replace existing destination: $normTarget")
            }
            val targetParent = normTarget.parent
                ?: throw GradleException("Move target has no parent directory: $normTarget")
            Files.createDirectories(targetParent)
            try {
                Files.move(normSource, normTarget, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                if (!isSameFileStore(normSource, targetParent)) {
                    throw GradleException(
                        "Atomic move not supported and source/destination are on different filesystems ($normSource -> $normTarget).",
                        e
                    )
                }
                try {
                    Files.move(normSource, normTarget)
                } catch (dirEx: DirectoryNotEmptyException) {
                    if (!isSameFileStore(normSource, targetParent)) {
                        throw GradleException(
                            "Fallback move refused across different filesystems ($normSource -> $normTarget).",
                            dirEx
                        )
                    }
                    copyDirectoryTree(normSource, normTarget)
                    if (verifyCopiedTarget != null && !verifyCopiedTarget(normTarget)) {
                        throw GradleException(
                            "Fallback move target failed verification ($normTarget); preserving source ($normSource).",
                            dirEx
                        )
                    }
                    val sourceParent = normSource.parent
                        ?: throw GradleException("Move source has no parent directory: $normSource")
                    deleteDirectoryTree(normSource, sourceParent)
                }
            }
        }

        fun writeJournal(journal: TxJournal, txRoot: Path) {
            val normRoot = normalizePath(txRoot)
            val normTxDir = requireContainedPath(journal.txDir, normRoot, "transaction directory")
            if (normTxDir.fileName.toString() != journal.txId) {
                throw GradleException("Transaction directory name does not match txId: $normTxDir vs ${journal.txId}")
            }
            val props = Properties()
            props.setProperty("version", "1")
            props.setProperty("txId", journal.txId)
            props.setProperty("kind", journal.kind.name)
            props.setProperty("phase", journal.phase.name)
            props.setProperty("txDir", normTxDir.toString())
            props.setProperty("targetKeys", journal.targets.keys.joinToString(","))
            for ((key, target) in journal.targets) {
                props.setProperty("target.$key.livePath", normalizePath(target.livePath).toString())
                props.setProperty("target.$key.originalState", target.originalState.name)
                props.setProperty("target.$key.backupState", target.backupState.name)
                props.setProperty("target.$key.installState", target.installState.name)
            }

            val sw = StringWriter()
            props.store(sw, "ZINK directory transaction journal")
            val bytes = sw.toString().toByteArray(Charsets.UTF_8)

            val tmpFile = requireContainedPath(normTxDir.resolve("journal.tmp"), normTxDir, "temp journal")
            val journalFile = requireContainedPath(normTxDir.resolve("journal.properties"), normTxDir, "journal")

            FileChannel.open(
                tmpFile,
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING,
                StandardOpenOption.WRITE
            ).use { channel ->
                val buf = ByteBuffer.wrap(bytes)
                while (buf.hasRemaining()) {
                    channel.write(buf)
                }
                channel.force(true)
            }

            try {
                Files.move(tmpFile, journalFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (e: AtomicMoveNotSupportedException) {
                if (!isSameFileStore(tmpFile, normTxDir)) {
                    throw GradleException("Journal temp file and target are on different filesystems: $tmpFile -> $journalFile", e)
                }
                Files.move(tmpFile, journalFile, StandardCopyOption.REPLACE_EXISTING)
            }
        }

        fun readAndValidateJournal(
            entry: Path,
            txRoot: Path,
            expectedKind: TxKind,
            specsByKey: Map<String, TxTargetSpec>
        ): TxJournal {
            val normRoot = normalizePath(txRoot)
            val normEntry = requireContainedPath(entry, normRoot, "transaction directory")
            if (normEntry.parent != normRoot || !Files.isDirectory(normEntry, LinkOption.NOFOLLOW_LINKS)) {
                throw GradleException("Unexpected entry in transaction root $normRoot: $normEntry. Preserving all files.")
            }

            val dirName = normEntry.fileName.toString()
            val parsedUuid = try {
                UUID.fromString(dirName)
            } catch (_: Exception) {
                throw GradleException("Unrecognized non-UUID transaction directory $normEntry. Preserving all files.")
            }
            if (parsedUuid.toString() != dirName) {
                throw GradleException("Non-canonical transaction directory name $normEntry. Preserving all files.")
            }

            val allowedEntries = setOf("staging", "backup", "failed", "journal.properties", "journal.tmp")
            Files.list(normEntry).use { stream ->
                stream.forEach { child ->
                    if (Files.isSymbolicLink(child) || child.fileName.toString() !in allowedEntries) {
                        throw GradleException("Unexpected entry inside transaction directory $normEntry: $child. Preserving all files.")
                    }
                }
            }

            val journalFile = normEntry.resolve("journal.properties")
            if (!Files.exists(journalFile, LinkOption.NOFOLLOW_LINKS) ||
                !Files.isRegularFile(journalFile, LinkOption.NOFOLLOW_LINKS)
            ) {
                throw GradleException("Missing valid journal.properties in $normEntry. Preserving all files.")
            }

            val props = Properties()
            try {
                Files.newBufferedReader(journalFile, Charsets.UTF_8).use { reader ->
                    props.load(reader)
                }
            } catch (e: Exception) {
                throw GradleException("Failed to parse journal.properties in $normEntry: ${e.message}. Preserving all files.", e)
            }

            fun reqProp(name: String): String =
                props.getProperty(name)?.takeIf { it.isNotBlank() }
                    ?: throw GradleException("Missing journal field '$name' in $normEntry. Preserving all files.")

            if (reqProp("version") != "1") {
                throw GradleException("Unsupported journal version in $normEntry. Preserving all files.")
            }
            val txId = reqProp("txId")
            if (txId != dirName) {
                throw GradleException("Journal txId '$txId' does not match directory '$dirName'. Preserving all files.")
            }
            val kind = try {
                TxKind.valueOf(reqProp("kind"))
            } catch (_: Exception) {
                throw GradleException("Invalid journal kind in $normEntry. Preserving all files.")
            }
            if (kind != expectedKind) {
                throw GradleException("Journal kind '$kind' does not match expected '$expectedKind' in $normEntry. Preserving all files.")
            }
            val phase = try {
                TxPhase.valueOf(reqProp("phase"))
            } catch (_: Exception) {
                throw GradleException("Invalid journal phase in $normEntry. Preserving all files.")
            }
            val recordedTxDir = normalizePath(Path.of(reqProp("txDir")))
            if (recordedTxDir != normEntry) {
                throw GradleException("Journal txDir '$recordedTxDir' does not match '$normEntry'. Preserving all files.")
            }
            val targetKeys = reqProp("targetKeys").split(",").filter { it.isNotEmpty() }
            if (targetKeys != specsByKey.keys.toList()) {
                throw GradleException("Journal targetKeys '$targetKeys' do not match expected '${specsByKey.keys}' in $normEntry. Preserving all files.")
            }

            val targets = linkedMapOf<String, TxTargetJournal>()
            for (key in targetKeys) {
                val spec = specsByKey[key]!!
                val livePath = normalizePath(Path.of(reqProp("target.$key.livePath")))
                if (livePath != normalizePath(spec.liveDir)) {
                    throw GradleException("Journal livePath '$livePath' does not match expected '${spec.liveDir}' in $normEntry. Preserving all files.")
                }
                val originalState = try {
                    IconPackState.valueOf(reqProp("target.$key.originalState"))
                } catch (_: Exception) {
                    throw GradleException("Invalid originalState for '$key' in $normEntry. Preserving all files.")
                }
                if (originalState == IconPackState.INVALID) {
                    throw GradleException("Journal records forbidden INVALID originalState for '$key' in $normEntry. Preserving all files.")
                }
                val backupState = try {
                    BackupMoveState.valueOf(reqProp("target.$key.backupState"))
                } catch (_: Exception) {
                    throw GradleException("Invalid backupState for '$key' in $normEntry. Preserving all files.")
                }
                val installState = try {
                    InstallMoveState.valueOf(reqProp("target.$key.installState"))
                } catch (_: Exception) {
                    throw GradleException("Invalid installState for '$key' in $normEntry. Preserving all files.")
                }
                targets[key] = TxTargetJournal(
                    key = key,
                    livePath = livePath,
                    originalState = originalState,
                    backupState = backupState,
                    installState = installState
                )
            }

            return TxJournal(
                txId = txId,
                kind = kind,
                phase = phase,
                txDir = normEntry,
                targets = targets
            )
        }

        fun allocateFailedDestination(txDir: Path, key: String): Path {
            val failedRoot = requireContainedPath(txDir.resolve("failed"), txDir, "failed-install root")
            val base = requireContainedPath(failedRoot.resolve(key), failedRoot, "failed-install dir")
            if (!Files.exists(base, LinkOption.NOFOLLOW_LINKS)) {
                return base
            }
            var suffix = 2
            while (suffix <= 1000) {
                val candidate = requireContainedPath(failedRoot.resolve("${key}_$suffix"), failedRoot, "failed-install dir")
                if (!Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
                    return candidate
                }
                suffix++
            }
            return requireContainedPath(failedRoot.resolve("${key}_${UUID.randomUUID()}"), failedRoot, "failed-install dir")
        }

        fun isDirectoryNonEmpty(dir: Path): Boolean {
            if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS) || !Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                return false
            }
            Files.list(dir).use { stream ->
                return stream.findFirst().isPresent
            }
        }

        fun cleanupRolledBackWorkspace(txDir: Path, txRoot: Path) {
            val normRoot = normalizePath(txRoot)
            val normTxDir = requireContainedPath(txDir, normRoot, "transaction directory")
            val stagingRoot = requireContainedPath(normTxDir.resolve("staging"), normTxDir, "staging dir")
            val backupRoot = requireContainedPath(normTxDir.resolve("backup"), normTxDir, "backup dir")
            val failedRoot = requireContainedPath(normTxDir.resolve("failed"), normTxDir, "failed dir")
            deleteDirectoryTree(stagingRoot, normTxDir)
            deleteDirectoryTree(backupRoot, normTxDir)
            if (!isDirectoryNonEmpty(failedRoot)) {
                deleteDirectoryTree(normTxDir, normRoot)
            }
        }

        fun rollbackTransaction(
            initialJournal: TxJournal,
            txRoot: Path,
            specsByKey: Map<String, TxTargetSpec>,
            validateCompleteLive: () -> Boolean
        ): TxJournal {
            val normRoot = normalizePath(txRoot)
            val normTxDir = requireContainedPath(initialJournal.txDir, normRoot, "transaction directory")
            var currentJournal = initialJournal

            data class TargetRollbackPlan(
                val moveLiveToFailed: Boolean,
                val restoreBackup: Boolean,
                val backupPath: Path
            )

            // Pass 1: Verify ALL required backups and original states before moving or touching any live directory
            val plan = linkedMapOf<String, TargetRollbackPlan>()
            for ((key, target) in currentJournal.targets) {
                val spec = specsByKey[key]!!
                val live = normalizePath(spec.liveDir)
                val backup = requireContainedPath(normTxDir.resolve("backup").resolve(key), normTxDir, "backup dir")
                val liveExists = Files.exists(live, LinkOption.NOFOLLOW_LINKS)
                val backupExists = Files.exists(backup, LinkOption.NOFOLLOW_LINKS)

                if (liveExists && Files.isSymbolicLink(live)) {
                    throw GradleException("CRITICAL: Live path is a symbolic link during rollback of ${currentJournal.txId}: $live. Preserving all directories.")
                }
                if (backupExists && Files.isSymbolicLink(backup)) {
                    throw GradleException("CRITICAL: Backup path is a symbolic link during rollback of ${currentJournal.txId}: $backup. Preserving all directories.")
                }

                when (target.originalState) {
                    IconPackState.ABSENT -> {
                        if (backupExists) {
                            throw GradleException("CRITICAL: Unexpected backup exists for originally ABSENT target '$key' in ${currentJournal.txId}. Preserving all directories.")
                        }
                        if (liveExists && currentJournal.phase == TxPhase.ROLLING_BACK && target.installState == InstallMoveState.MOVED_TO_FAILED) {
                            throw GradleException("CRITICAL: Ambiguous live directory '$live' remains after MOVED_TO_FAILED for ABSENT target '$key' in ${currentJournal.txId}. Preserving all directories.")
                        }
                        plan[key] = TargetRollbackPlan(
                            moveLiveToFailed = liveExists,
                            restoreBackup = false,
                            backupPath = backup
                        )
                    }
                    IconPackState.VALID -> {
                        if (backupExists) {
                            if (!Files.isDirectory(backup, LinkOption.NOFOLLOW_LINKS) || !spec.validateDir(backup.toFile())) {
                                throw GradleException("CRITICAL: Required backup for '$key' is invalid at $backup in ${currentJournal.txId}. Preserving all directories.")
                            }
                            plan[key] = TargetRollbackPlan(
                                moveLiveToFailed = liveExists,
                                restoreBackup = true,
                                backupPath = backup
                            )
                        } else {
                            val alreadyInLive = liveExists &&
                                Files.isDirectory(live, LinkOption.NOFOLLOW_LINKS) &&
                                spec.validateDir(live.toFile()) &&
                                (
                                    currentJournal.phase == TxPhase.BACKING_UP ||
                                        (currentJournal.phase == TxPhase.ROLLING_BACK &&
                                            (target.backupState == BackupMoveState.RESTORE_INTENDED ||
                                                target.backupState == BackupMoveState.RESTORED)) ||
                                        (target.backupState == BackupMoveState.NONE && target.installState == InstallMoveState.NONE)
                                    )
                            if (!alreadyInLive) {
                                throw GradleException("CRITICAL: Required backup for '$key' is missing and original live state is unverified in ${currentJournal.txId}. Preserving all directories.")
                            }
                            plan[key] = TargetRollbackPlan(
                                moveLiveToFailed = false,
                                restoreBackup = false,
                                backupPath = backup
                            )
                        }
                    }
                    IconPackState.INVALID -> {
                        throw GradleException("CRITICAL: Invalid originalState recorded for '$key' in ${currentJournal.txId}. Preserving all directories.")
                    }
                }
            }

            if (currentJournal.phase != TxPhase.ROLLING_BACK) {
                currentJournal = currentJournal.copy(phase = TxPhase.ROLLING_BACK)
                writeJournal(currentJournal, normRoot)
            }

            // Pass 2a: Move failed/partial live replacements into transaction-specific failed-install location
            for ((key, targetPlan) in plan) {
                if (!targetPlan.moveLiveToFailed) continue
                val spec = specsByKey[key]!!
                val updatedTargets = currentJournal.targets.toMutableMap()
                updatedTargets[key] = updatedTargets[key]!!.copy(installState = InstallMoveState.FAILED_MOVE_INTENDED)
                currentJournal = currentJournal.copy(targets = updatedTargets)
                writeJournal(currentJournal, normRoot)

                val failedDest = allocateFailedDestination(normTxDir, key)
                safeMoveDirectory(spec.liveDir, failedDest)

                updatedTargets[key] = updatedTargets[key]!!.copy(installState = InstallMoveState.MOVED_TO_FAILED)
                currentJournal = currentJournal.copy(targets = updatedTargets)
                writeJournal(currentJournal, normRoot)
            }

            // Pass 2b: Restore verified backups to original live locations
            for ((key, targetPlan) in plan) {
                if (!targetPlan.restoreBackup) continue
                val spec = specsByKey[key]!!
                val updatedTargets = currentJournal.targets.toMutableMap()
                updatedTargets[key] = updatedTargets[key]!!.copy(backupState = BackupMoveState.RESTORE_INTENDED)
                currentJournal = currentJournal.copy(targets = updatedTargets)
                writeJournal(currentJournal, normRoot)

                safeMoveDirectory(
                    source = targetPlan.backupPath,
                    target = spec.liveDir,
                    verifyCopiedTarget = { spec.validateDir(it.toFile()) }
                )

                updatedTargets[key] = updatedTargets[key]!!.copy(backupState = BackupMoveState.RESTORED)
                currentJournal = currentJournal.copy(targets = updatedTargets)
                writeJournal(currentJournal, normRoot)
            }

            // Pass 3: Validate restored directories and complete pair before committing rollback
            for ((key, target) in currentJournal.targets) {
                val spec = specsByKey[key]!!
                val live = normalizePath(spec.liveDir)
                when (target.originalState) {
                    IconPackState.ABSENT -> {
                        if (Files.exists(live, LinkOption.NOFOLLOW_LINKS)) {
                            throw GradleException("CRITICAL: Rollback verification failed; originally ABSENT directory still exists at $live. Preserving recovery material at $normTxDir.")
                        }
                    }
                    IconPackState.VALID -> {
                        if (!Files.exists(live, LinkOption.NOFOLLOW_LINKS) || !spec.validateDir(live.toFile())) {
                            throw GradleException("CRITICAL: Rollback verification failed for restored '$key' at $live. Preserving recovery material at $normTxDir.")
                        }
                    }
                    IconPackState.INVALID -> {
                        throw GradleException("CRITICAL: Unexpected INVALID state during rollback validation.")
                    }
                }
            }
            if (currentJournal.targets.values.all { it.originalState == IconPackState.VALID } && !validateCompleteLive()) {
                throw GradleException("CRITICAL: Rollback pair validation failed after restoration. Preserving recovery material at $normTxDir.")
            }

            currentJournal = currentJournal.copy(phase = TxPhase.ROLLED_BACK)
            writeJournal(currentJournal, normRoot)
            cleanupRolledBackWorkspace(normTxDir, normRoot)
            return currentJournal
        }

        fun recoverTransactions(
            txRoot: Path,
            kind: TxKind,
            specs: List<TxTargetSpec>,
            validateCompleteLive: () -> Boolean
        ) {
            val normRoot = normalizePath(txRoot)
            if (!Files.exists(normRoot, LinkOption.NOFOLLOW_LINKS)) {
                return
            }
            if (!Files.isDirectory(normRoot, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(normRoot)) {
                throw GradleException("Transaction root is not a real directory: $normRoot")
            }

            val specsByKey = specs.associateBy { it.key }
            val entries = Files.list(normRoot).use { stream ->
                stream.sorted(Comparator.comparing { it.fileName.toString() }).toList()
            }
            if (entries.isEmpty()) return

            // Remove only transaction directories abandoned before the first journal was written.
            // Staging and live-directory moves cannot begin before that initial journal succeeds.
            for (entry in entries) {
                val candidate = normalizePath(entry)

                if (!Files.isDirectory(candidate, LinkOption.NOFOLLOW_LINKS) ||
                    Files.isSymbolicLink(candidate)
                ) {
                    continue
                }

                val journalFile = candidate.resolve("journal.properties")
                if (Files.exists(journalFile, LinkOption.NOFOLLOW_LINKS)) {
                    continue
                }

                val children = Files.list(candidate).use { stream ->
                    stream.toList()
                }

                val safePreJournalOrphan = children.all { child ->
                    !Files.isSymbolicLink(child) &&
                            child.fileName.toString() == "journal.tmp" &&
                            Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS)
                }

                if (!safePreJournalOrphan) {
                    throw GradleException(
                        "Transaction directory has no journal but contains unexpected recovery data: $candidate. Preserving all files."
                    )
                }

                logger.lifecycle("Removing empty pre-journal transaction directory: $candidate")
                deleteDirectoryTree(candidate, normRoot)
            }

            val remainingEntries = Files.list(normRoot).use { stream ->
                stream.sorted(Comparator.comparing { it.fileName.toString() }).toList()
            }

            // Validate every remaining journal before attempting recovery.
            val parsedJournals = remainingEntries.map { entry ->
                readAndValidateJournal(entry, normRoot, kind, specsByKey)
            }

            val unfinished = parsedJournals.filter {
                it.phase != TxPhase.COMMITTED && it.phase != TxPhase.ROLLED_BACK
            }
            if (unfinished.size > 1) {
                throw GradleException(
                    "Multiple unfinished ${kind.name} transactions found in $normRoot (${unfinished.map { it.txId }}). Recovery is ambiguous; preserving all files."
                )
            }

            for (journal in parsedJournals) {
                val normTxDir = requireContainedPath(journal.txDir, normRoot, "transaction directory")
                when (journal.phase) {
                    TxPhase.COMMITTED -> {
                        deleteDirectoryTree(normTxDir, normRoot)
                    }
                    TxPhase.ROLLED_BACK -> {
                        cleanupRolledBackWorkspace(normTxDir, normRoot)
                    }
                    TxPhase.PREPARING -> {
                        val backupRoot = normTxDir.resolve("backup")
                        val failedRoot = normTxDir.resolve("failed")
                        val hasMovedState = journal.targets.values.any {
                            it.backupState != BackupMoveState.NONE || it.installState != InstallMoveState.NONE
                        }
                        if (hasMovedState || isDirectoryNonEmpty(backupRoot) || isDirectoryNonEmpty(failedRoot)) {
                            throw GradleException("Ambiguous PREPARING transaction ${journal.txId} has backup/failed artifacts. Preserving all files.")
                        }
                        deleteDirectoryTree(normTxDir, normRoot)
                    }
                    TxPhase.BACKING_UP -> {
                        val failedRoot = normTxDir.resolve("failed")
                        val hasInstallMoves = journal.targets.values.any { it.installState != InstallMoveState.NONE }
                        if (hasInstallMoves || isDirectoryNonEmpty(failedRoot)) {
                            throw GradleException("Ambiguous BACKING_UP transaction ${journal.txId} has install/failed state. Preserving all files.")
                        }
                        logger.lifecycle("Recovering interrupted ${kind.name} transaction ${journal.txId} from phase BACKING_UP.")
                        rollbackTransaction(journal, normRoot, specsByKey, validateCompleteLive)
                    }
                    TxPhase.INSTALLING, TxPhase.VALIDATING_INSTALL -> {
                        val allNewInstalledAndValid = journal.targets.entries.all { (key, target) ->
                            val spec = specsByKey[key]!!
                            val live = normalizePath(spec.liveDir)
                            val staging = normTxDir.resolve("staging").resolve(key)
                            val backup = normTxDir.resolve("backup").resolve(key)
                            val hasExpectedBackup = target.originalState != IconPackState.VALID ||
                                Files.exists(backup, LinkOption.NOFOLLOW_LINKS)
                            Files.exists(live, LinkOption.NOFOLLOW_LINKS) &&
                                !Files.exists(staging, LinkOption.NOFOLLOW_LINKS) &&
                                hasExpectedBackup &&
                                spec.validateDir(live.toFile())
                        } && validateCompleteLive()

                        if (allNewInstalledAndValid) {
                            logger.lifecycle("Recovered completed ${kind.name} transaction ${journal.txId}; marking COMMITTED.")
                            val committed = journal.copy(phase = TxPhase.COMMITTED)
                            writeJournal(committed, normRoot)
                            deleteDirectoryTree(normTxDir, normRoot)
                        } else {
                            logger.lifecycle("Recovering incomplete ${kind.name} transaction ${journal.txId} from phase ${journal.phase}; restoring original state.")
                            rollbackTransaction(journal, normRoot, specsByKey, validateCompleteLive)
                        }
                    }
                    TxPhase.ROLLING_BACK -> {
                        logger.lifecycle("Resuming interrupted rollback for ${kind.name} transaction ${journal.txId}.")
                        rollbackTransaction(journal, normRoot, specsByKey, validateCompleteLive)
                    }
                }
            }
        }

        fun executeDirectoryTransaction(
            txRoot: Path,
            kind: TxKind,
            specs: List<TxTargetSpec>,
            stageTarget: (key: String, stagingDest: Path) -> Unit,
            validateCompleteStaging: (Map<String, Path>) -> Boolean,
            validateCompleteLive: () -> Boolean,
            failureMessagePrefix: String
        ): TxOutcome {
            val normRoot = normalizePath(txRoot)
            val specsByKey = specs.associateBy { it.key }

            // 1. Recover any unfinished transactions before touching or inspecting live state
            recoverTransactions(normRoot, kind, specs, validateCompleteLive)

            // 2. Inspect original live states independently
            val originalStates = linkedMapOf<String, IconPackState>()
            for (spec in specs) {
                val live = normalizePath(spec.liveDir)
                val state = when {
                    !Files.exists(live, LinkOption.NOFOLLOW_LINKS) -> IconPackState.ABSENT
                    Files.isSymbolicLink(live) || !Files.isDirectory(live, LinkOption.NOFOLLOW_LINKS) -> IconPackState.INVALID
                    spec.validateDir(live.toFile()) -> IconPackState.VALID
                    else -> IconPackState.INVALID
                }
                originalStates[spec.key] = state
            }

            if (originalStates.values.any { it == IconPackState.INVALID }) {
                logger.error("CRITICAL: Existing ${kind.name} directories are in an invalid/corrupted state ($originalStates). Aborting without modification.")
                return TxOutcome.REJECTED_INVALID_EXISTING
            }
            if (originalStates.values.all { it == IconPackState.VALID } && !validateCompleteLive()) {
                logger.error("CRITICAL: Existing ${kind.name} directories failed whole-pack validation. Aborting without modification.")
                return TxOutcome.REJECTED_INVALID_EXISTING
            }

            // 3. Allocate unique transaction directory (never reuse/overwrite)
            Files.createDirectories(normRoot)
            var txId = UUID.randomUUID().toString()
            var txDir = requireContainedPath(normRoot.resolve(txId), normRoot, "transaction directory")
            while (Files.exists(txDir, LinkOption.NOFOLLOW_LINKS)) {
                txId = UUID.randomUUID().toString()
                txDir = requireContainedPath(normRoot.resolve(txId), normRoot, "transaction directory")
            }
            Files.createDirectory(txDir)

            var journal = TxJournal(
                txId = txId,
                kind = kind,
                phase = TxPhase.PREPARING,
                txDir = txDir,
                targets = specs.associate { spec ->
                    spec.key to TxTargetJournal(
                        key = spec.key,
                        livePath = normalizePath(spec.liveDir),
                        originalState = originalStates[spec.key]!!,
                        backupState = BackupMoveState.NONE,
                        installState = InstallMoveState.NONE
                    )
                }
            )
            writeJournal(journal, normRoot)

            // 4. Stage and validate complete replacement before touching any live data
            val stagedPaths = linkedMapOf<String, Path>()
            try {
                for (spec in specs) {
                    val stagedDir = requireContainedPath(txDir.resolve("staging").resolve(spec.key), txDir, "staging dir")
                    stageTarget(spec.key, stagedDir)
                    if (!Files.exists(stagedDir, LinkOption.NOFOLLOW_LINKS) || !spec.validateDir(stagedDir.toFile())) {
                        deleteDirectoryTree(txDir, normRoot)
                        return TxOutcome.REJECTED_INVALID_STAGING
                    }
                    stagedPaths[spec.key] = stagedDir
                }
                if (!validateCompleteStaging(stagedPaths)) {
                    deleteDirectoryTree(txDir, normRoot)
                    return TxOutcome.REJECTED_INVALID_STAGING
                }
            } catch (e: Exception) {
                deleteDirectoryTree(txDir, normRoot)
                throw e
            }

            // 5. Execute journaled backup -> install -> validate -> commit (or rollback on failure)
            try {
                journal = journal.copy(phase = TxPhase.BACKING_UP)
                writeJournal(journal, normRoot)

                for (spec in specs) {
                    if (originalStates[spec.key] == IconPackState.VALID) {
                        val updatedTargets = journal.targets.toMutableMap()
                        updatedTargets[spec.key] = updatedTargets[spec.key]!!.copy(backupState = BackupMoveState.INTENDED)
                        journal = journal.copy(targets = updatedTargets)
                        writeJournal(journal, normRoot)

                        val backupDir = requireContainedPath(txDir.resolve("backup").resolve(spec.key), txDir, "backup dir")
                        safeMoveDirectory(
                            source = spec.liveDir,
                            target = backupDir,
                            verifyCopiedTarget = { spec.validateDir(it.toFile()) }
                        )
                        if (!spec.validateDir(backupDir.toFile())) {
                            throw GradleException("Backup verification failed for '${spec.key}' at $backupDir.")
                        }

                        updatedTargets[spec.key] = updatedTargets[spec.key]!!.copy(backupState = BackupMoveState.COMPLETED)
                        journal = journal.copy(targets = updatedTargets)
                        writeJournal(journal, normRoot)
                    }
                }

                // Confirm all required backups are available and valid and live destinations are clear
                for (spec in specs) {
                    val live = normalizePath(spec.liveDir)
                    if (Files.exists(live, LinkOption.NOFOLLOW_LINKS)) {
                        throw GradleException("Live destination still exists before installation: $live")
                    }
                    if (originalStates[spec.key] == IconPackState.VALID) {
                        val backupDir = requireContainedPath(txDir.resolve("backup").resolve(spec.key), txDir, "backup dir")
                        if (!Files.exists(backupDir, LinkOption.NOFOLLOW_LINKS) || !spec.validateDir(backupDir.toFile())) {
                            throw GradleException("Required backup missing or invalid before installation: $backupDir")
                        }
                    }
                }

                journal = journal.copy(phase = TxPhase.INSTALLING)
                writeJournal(journal, normRoot)

                for (spec in specs) {
                    val updatedTargets = journal.targets.toMutableMap()
                    updatedTargets[spec.key] = updatedTargets[spec.key]!!.copy(installState = InstallMoveState.INTENDED)
                    journal = journal.copy(targets = updatedTargets)
                    writeJournal(journal, normRoot)

                    val stagedDir = stagedPaths[spec.key]!!
                    safeMoveDirectory(stagedDir, spec.liveDir)

                    updatedTargets[spec.key] = updatedTargets[spec.key]!!.copy(installState = InstallMoveState.COMPLETED)
                    journal = journal.copy(targets = updatedTargets)
                    writeJournal(journal, normRoot)
                }

                journal = journal.copy(phase = TxPhase.VALIDATING_INSTALL)
                writeJournal(journal, normRoot)

                val allSingleValid = specs.all { spec ->
                    Files.exists(spec.liveDir, LinkOption.NOFOLLOW_LINKS) && spec.validateDir(spec.liveDir.toFile())
                }
                if (allSingleValid && validateCompleteLive()) {
                    journal = journal.copy(phase = TxPhase.COMMITTED)
                    writeJournal(journal, normRoot)
                    deleteDirectoryTree(txDir, normRoot)
                    return TxOutcome.COMMITTED
                }

                logger.error("Applied ${kind.name} failed post-installation validation. Initiating rollback.")
                rollbackTransaction(journal, normRoot, specsByKey, validateCompleteLive)
                return TxOutcome.ROLLED_BACK
            } catch (e: Exception) {
                logger.error("$failureMessagePrefix: ${e.message}")
                rollbackTransaction(journal, normRoot, specsByKey, validateCompleteLive)
                throw GradleException("$failureMessagePrefix: ${e.message}", e)
            }
        }

        fun applyPack(sourceRes: File, sourceAssets: File): Boolean {
            if (!validatePack(sourceRes, sourceAssets)) return false

            val buildTxRoot = layout.buildDirectory.dir("generated/zinkIconPack_tx").get().asFile.toPath()
            val specs = listOf(
                TxTargetSpec("res", outputResDir.toPath(), ::validateResDir),
                TxTargetSpec("assets", outputAssetsDir.toPath(), ::validateAssetsDir)
            )

            return when (
                executeDirectoryTransaction(
                    txRoot = buildTxRoot,
                    kind = TxKind.BUILD_OUTPUT,
                    specs = specs,
                    stageTarget = { key, stagingDest ->
                        val src = if (key == "res") sourceRes.toPath() else sourceAssets.toPath()
                        copyDirectoryTree(src, stagingDest)
                    },
                    validateCompleteStaging = { staged ->
                        val stagedRes = staged["res"]!!.toFile()
                        val stagedAssets = staged["assets"]!!.toFile()
                        validateResDir(stagedRes) && validateAssetsDir(stagedAssets) && validatePack(stagedRes, stagedAssets)
                    },
                    validateCompleteLive = {
                        validateResDir(outputResDir) &&
                            validateAssetsDir(outputAssetsDir) &&
                            validatePack(outputResDir, outputAssetsDir)
                    },
                    failureMessagePrefix = "Error applying pack to build outputs"
                )
            ) {
                TxOutcome.COMMITTED -> true
                TxOutcome.REJECTED_INVALID_EXISTING,
                TxOutcome.REJECTED_INVALID_STAGING,
                TxOutcome.ROLLED_BACK -> false
            }
        }

        var conn: HttpURLConnection? = null
        var publishedCount = 0
        var eligibleCount = 0
        var successCount = 0
        var failCount = 0

        try {
            val queryUrl = "https://firestore.googleapis.com/v1/projects/zink-studio/databases/(default)/documents:runQuery"
            val queryJson = """
                {
                  "structuredQuery": {
                    "from": [{ "collectionId": "icons" }],
                    "where": {
                      "fieldFilter": {
                        "field": { "fieldPath": "published" },
                        "op": "EQUAL",
                        "value": { "booleanValue": true }
                      }
                    }
                  }
                }
            """.trimIndent()

            conn = URI(queryUrl).toURL().openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            conn.doOutput = true
            conn.outputStream.use { it.write(queryJson.toByteArray(Charsets.UTF_8)) }

            if (conn.responseCode !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                throw GradleException("Firestore query failed HTTP ${conn.responseCode}: $err")
            }

            val responseText = conn.inputStream.use { input ->
                val buffer = ByteArrayOutputStream()
                val data = ByteArray(8192)
                var totalRead = 0L
                var read = input.read(data)
                while (read >= 0) {
                    totalRead += read
                    if (totalRead > 15 * 1024 * 1024) {
                        throw GradleException("Firestore response exceeded 15MB limit ($totalRead bytes)")
                    }
                    buffer.write(data, 0, read)
                    read = input.read(data)
                }
                String(buffer.toByteArray(), Charsets.UTF_8)
            }

            val slurper = groovy.json.JsonSlurper()
            val jsonList = slurper.parseText(responseText) as? List<*> ?: emptyList<Any>()
            publishedCount = jsonList.size

            val successfulMappings = mutableListOf<Pair<String, Pair<String, String>>>()
            val generatedDrawableNames = mutableListOf<String>()
            val seenComponents = mutableSetOf<String>()
            val seenResNames = mutableSetOf<String>()

            for (item in jsonList) {
                if (item !is Map<*, *>) continue
                val doc = item["document"] as? Map<*, *> ?: continue
                val fields = doc["fields"] as? Map<*, *> ?: continue

                fun getStr(fieldName: String): String {
                    val f = fields[fieldName] as? Map<*, *> ?: return ""
                    return (f["stringValue"] as? String)?.trim().orEmpty()
                }

                val name = getStr("name")
                val pkg = getStr("packageName")
                val act = getStr("activityName")
                val imageUrl = getStr("imageUrl")

                if (name.isBlank() || pkg.isBlank() || act.isBlank() || imageUrl.isBlank()) continue

                eligibleCount++
                val compKey = "$pkg/$act".lowercase()
                if (!seenComponents.add(compKey)) continue

                val cleanPkg = pkg.trim().lowercase().replace(Regex("[^a-z0-9_]"), "_")
                val simpleAct = act.trim().substringAfterLast('.').lowercase().replace(Regex("[^a-z0-9_]"), "_")
                val baseRes = "zink_ic_" + if (cleanPkg.startsWith("zink_ic_")) cleanPkg.removePrefix("zink_ic_") else cleanPkg
                var resName = if (simpleAct.isNotBlank() && simpleAct != "mainactivity" && !baseRes.endsWith(simpleAct)) {
                    "${baseRes}_$simpleAct"
                } else baseRes

                var counter = 2
                while (!seenResNames.add(resName)) {
                    resName = "${baseRes}_$counter"
                    counter++
                }

                var imgConn: HttpURLConnection? = null
                try {
                    imgConn = URI(imageUrl).toURL().openConnection() as HttpURLConnection
                    imgConn.connectTimeout = 10000
                    imgConn.readTimeout = 10000
                    if (imgConn.responseCode in 200..299) {
                        val contentLength = imgConn.contentLength
                        if (contentLength > 15 * 1024 * 1024) {
                            failCount++
                            continue
                        }
                        val bytes = try {
                            imgConn.inputStream.use { input ->
                                val buffer = ByteArrayOutputStream()
                                val data = ByteArray(8192)
                                var totalRead = 0L
                                var read = input.read(data)
                                while (read >= 0) {
                                    totalRead += read
                                    if (totalRead > 15 * 1024 * 1024) {
                                        throw GradleException("Image download exceeded 15MB limit")
                                    }
                                    buffer.write(data, 0, read)
                                    read = input.read(data)
                                }
                                buffer.toByteArray()
                            }
                        } catch (_: Exception) {
                            failCount++
                            continue
                        }

                        val isPng = bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()
                        val isJpeg = bytes.size >= 4 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()

                        if ((isPng || isJpeg) && bytes.size > 0 && bytes.size <= 15 * 1024 * 1024) {
                            val ext = if (isPng) "png" else "jpg"
                            val targetFile = File(tempDrawableNodpiDir, "$resName.$ext")
                            targetFile.writeBytes(bytes)
                            successfulMappings.add(Pair(resName, Pair(pkg, act)))
                            generatedDrawableNames.add(resName)
                            successCount++
                        } else {
                            failCount++
                        }
                    } else {
                        failCount++
                    }
                } catch (e: Exception) {
                    failCount++
                    logger.warn("Failed to download image for '$name' ($pkg): ${e.message}")
                } finally {
                    imgConn?.disconnect()
                }
            }

            logger.lifecycle("Icon Pack Sync Stats -> Published: $publishedCount, Eligible: $eligibleCount, Success: $successCount, Failed: $failCount")

            if (successfulMappings.isEmpty()) {
                throw GradleException("All remote icon downloads failed validation")
            }

            fun escapeXml(text: String): String {
                return text.replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace(">", "&gt;")
                    .replace("\"", "&quot;")
                    .replace("'", "&apos;")
            }

            val appfilterSb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n    <!-- Masking rules for unthemed apps -->\n    <scale factor=\"0.74\" />\n\n    <!-- App Mappings -->\n")
            for (mapping in successfulMappings) {
                val resName = mapping.first
                val pkg = mapping.second.first
                val act = mapping.second.second
                val escPkg = escapeXml(pkg)
                val escAct = escapeXml(act)
                appfilterSb.append("    <item component=\"ComponentInfo{$escPkg/$escAct}\" drawable=\"$resName\" />\n")
            }
            appfilterSb.append("</resources>\n")
            val appfilterText = appfilterSb.toString()

            val drawableSb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n    <version>1</version>\n    <category title=\"All Icons\" />\n")
            for (name in generatedDrawableNames.distinct().sorted()) {
                drawableSb.append("    <item drawable=\"$name\" />\n")
            }
            drawableSb.append("</resources>\n")
            val drawableText = drawableSb.toString()

            val themeSb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<resources>\n    <version>1</version>\n    <category title=\"In-App Remote Catalogue\" />\n")
            for (name in generatedDrawableNames.distinct().sorted()) {
                themeSb.append("    <item drawable=\"$name\" />\n")
            }
            themeSb.append("</resources>\n")
            val themeText = themeSb.toString()

            File(tempXmlDir, "appfilter.xml").writeText(appfilterText)
            File(tempXmlDir, "drawable.xml").writeText(drawableText)
            File(tempXmlDir, "theme_resources.xml").writeText(themeText)

            File(tempAssetsDir, "appfilter.xml").writeText(appfilterText)
            File(tempAssetsDir, "drawable.xml").writeText(drawableText)

            // Validate newly generated temporary pack before replacing
            if (!validatePack(tempResDir, tempAssetsDir)) {
                throw GradleException("Newly generated icon pack failed validation checks.")
            }

            // Protect against substantially incomplete packs if fallback exists
            if (fallbackResDir.exists() && validatePack(fallbackResDir, fallbackAssetsDir)) {
                val oldFilesCount = File(fallbackResDir, "drawable-nodpi").listFiles()?.size ?: 0
                if (successCount < oldFilesCount * 0.8 && oldFilesCount >= 94) {
                    logger.warn("New pack has significantly fewer icons ($successCount) than previous fallback ($oldFilesCount). Preserving fallback.")
                    throw GradleException("New icon pack is substantially incomplete compared to last-known-good fallback.")
                }
            }

            // Crash-safe persistent fallback update:
            val fallbackTxRoot = File(fallbackDir.parentFile, ".icon_pack_fallback_tx").toPath()
            val fallbackSpecs = listOf(
                TxTargetSpec(
                    key = "fallback",
                    liveDir = fallbackDir.toPath(),
                    validateDir = { dir -> validatePack(File(dir, "res"), File(dir, "assets")) }
                )
            )
            when (
                executeDirectoryTransaction(
                    txRoot = fallbackTxRoot,
                    kind = TxKind.PERSISTENT_FALLBACK,
                    specs = fallbackSpecs,
                    stageTarget = { _, stagingDest ->
                        Files.createDirectories(stagingDest)
                        copyDirectoryTree(tempResDir.toPath(), stagingDest.resolve("res"))
                        copyDirectoryTree(tempAssetsDir.toPath(), stagingDest.resolve("assets"))
                    },
                    validateCompleteStaging = { staged ->
                        val stagedFallback = staged["fallback"]!!.toFile()
                        validatePack(File(stagedFallback, "res"), File(stagedFallback, "assets"))
                    },
                    validateCompleteLive = {
                        validatePack(fallbackResDir, fallbackAssetsDir)
                    },
                    failureMessagePrefix = "Persistent fallback update failed"
                )
            ) {
                TxOutcome.COMMITTED -> Unit
                TxOutcome.REJECTED_INVALID_EXISTING ->
                    throw GradleException("Primary fallback is corrupted and cannot be overwritten; preserving existing directory at ${fallbackDir.absolutePath}.")
                TxOutcome.REJECTED_INVALID_STAGING ->
                    throw GradleException("Failed to validate temporary fallback staging snapshot.")
                TxOutcome.ROLLED_BACK ->
                    throw GradleException("Fallback replacement verification failed; rolled back to previous snapshot.")
            }

            // Apply pack to build output using hardened applyPack()
            if (!applyPack(tempResDir, tempAssetsDir)) {
                throw GradleException("Failed to apply generated icon pack to build outputs.")
            }

            logger.lifecycle("Successfully generated and validated ZINK icon pack (${successfulMappings.size} items).")

        } catch (e: Exception) {
            logger.warn("Icon pack network synchronization failed: ${e.message}. Using offline fallback resources.")
            if (fallbackResDir.exists() && validatePack(fallbackResDir, fallbackAssetsDir)) {
                // Outer exception handler: use persistent fallback in read-only mode without modifying or deleting it
                if (applyPack(fallbackResDir, fallbackAssetsDir)) {
                    logger.lifecycle("Successfully restored and validated persistent offline icon pack fallback from .icon_pack_fallback.")
                } else {
                    logger.error("Failed to apply persistent offline fallback pack.")
                    throw GradleException("Failed to apply persistent offline fallback pack", e)
                }
            } else {
                logger.error("No valid persistent offline icon pack fallback snapshot available.")
                throw GradleException("Failed to generate ZINK launcher icon pack and no valid persistent offline fallback available: ${e.message}", e)
            }
        } finally {
            conn?.disconnect()
            tempResDir.deleteRecursively()
            tempAssetsDir.deleteRecursively()
        }
    }
}

tasks.named("preBuild") {
    dependsOn(generateZinkIconPack)
}
