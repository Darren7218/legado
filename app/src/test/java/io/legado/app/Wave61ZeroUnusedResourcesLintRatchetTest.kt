package io.legado.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave61ZeroUnusedResourcesLintRatchetTest {

    private fun repoFile(relativePath: String): File {
        return listOf(File(relativePath), File("..", relativePath)).first { it.exists() }
    }

    @Test
    fun lintXmlEnforcesUnusedResourcesAsErrorWith31Rules() {
        val lintXml = repoFile("app/lint.xml").readText()
        assertTrue(lintXml.contains("<issue id=\"UnusedResources\" severity=\"error\" />"))
        val errorRules = Regex("""severity="error"""").findAll(lintXml).count()
        assertEquals(31, errorRules)
    }

    @Test
    fun deadResourcesAndDimenReflectionHelpersAreRemoved() {
        assertFalse(File("app/src/main/res/layout/video_player_control.xml").exists())
        assertFalse(File("src/main/res/layout/video_player_control.xml").exists())

        val arrays = repoFile("app/src/main/res/values/arrays.xml").readText()
        assertFalse(arrays.contains("name=\"default_app_variant\""))
        assertFalse(arrays.contains("name=\"default_app_variant_value\""))

        val contextExt = repoFile("app/src/main/java/io/legado/app/utils/ContextExtensions.kt").readText()
        assertFalse(contextExt.contains("val Context.statusBarHeight"))
        assertFalse(contextExt.contains("val Context.navigationBarHeight"))
        assertFalse(contextExt.contains("getIdentifier(\"status_bar_height\""))
        assertFalse(contextExt.contains("getIdentifier(\"navigation_bar_height\""))
    }

    private fun assertEquals(expected: Int, actual: Int) {
        org.junit.Assert.assertEquals(expected, actual)
    }
}
