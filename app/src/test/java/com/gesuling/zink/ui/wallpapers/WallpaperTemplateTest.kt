package com.gesuling.zink.ui.wallpapers

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.imageio.ImageIO

class WallpaperTemplateTest {

    @Test
    fun templateImagesExistAndHaveValidDimensions() {
        val homeFile = File("src/main/res/drawable-nodpi/preview_home_template.png")
        val lockFile = File("src/main/res/drawable-nodpi/preview_lock_template.png")

        assertTrue("Home template file must exist", homeFile.exists())
        assertTrue("Lock template file must exist", lockFile.exists())

        val homeImg = ImageIO.read(homeFile)
        val lockImg = ImageIO.read(lockFile)

        assertNotNull(homeImg)
        assertNotNull(lockImg)

        val wH = homeImg.width
        val hH = homeImg.height
        val wL = lockImg.width
        val hL = lockImg.height

        assertTrue(wH > 0 && hH > 0)
        assertTrue(wL > 0 && hL > 0)
    }
}
