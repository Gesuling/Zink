package com.gesuling.zink.generator

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.FileImageOutputStream

class ImageOptimizationTest {

    @Test
    fun optimizeDrawableNodpiImagesWithoutModifyingSources() {
        val sourceDir = File("src/main/res/drawable-nodpi")
        if (!sourceDir.isDirectory) return

        val tempDir = Files.createTempDirectory("zink-image-optimization").toFile()

        try {
            var totalBefore = 0L
            var totalAfter = 0L
            var processed = 0

            sourceDir.listFiles()
                ?.filter {
                    it.isFile && it.extension.lowercase() in
                        setOf("jpg", "jpeg", "png")
                }
                ?.forEach { source ->
                    val originalBytes = source.readBytes()
                    totalBefore += originalBytes.size

                    val image = ImageIO.read(source) ?: return@forEach
                    val format = if (source.extension.lowercase() == "png") {
                        "png"
                    } else {
                        "jpeg"
                    }

                    val output = File(tempDir, source.name)
                    val writers = ImageIO.getImageWritersByFormatName(format)
                    assertTrue("No image writer available for $format", writers.hasNext())

                    val writer = writers.next()
                    try {
                        val params = writer.defaultWriteParam.apply {
                            if (canWriteCompressed() && format == "jpeg") {
                                compressionMode = ImageWriteParam.MODE_EXPLICIT
                                compressionQuality = 0.90f
                            }
                        }

                        FileImageOutputStream(output).use { stream ->
                            writer.output = stream
                            writer.write(
                                null,
                                javax.imageio.IIOImage(image, null, null),
                                params
                            )
                        }
                    } finally {
                        writer.dispose()
                    }

                    assertTrue("Optimized image is missing: ${source.name}", output.isFile)
                    assertTrue(
                        "Optimized image cannot be decoded: ${source.name}",
                        ImageIO.read(output) != null
                    )

                    totalAfter += output.length()
                    processed++
                }

            assertTrue("No drawable images were processed", processed > 0)

            println(
                "Temporary optimization complete. " +
                    "Images: $processed, " +
                    "Before: ${totalBefore / 1024} KB, " +
                    "After: ${totalAfter / 1024} KB"
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
