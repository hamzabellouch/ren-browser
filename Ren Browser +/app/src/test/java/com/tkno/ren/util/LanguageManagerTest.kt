package com.tkno.ren.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageManagerTest {

    @Test
    fun isValidLangCode_blocksTraversalAndInvalidCodes() {
        assertTrue(LanguageManager.isValidLangCode("ar"))
        assertTrue(LanguageManager.isValidLangCode("fr"))
        assertTrue(LanguageManager.isValidLangCode("zh-CN"))
        assertTrue(LanguageManager.isValidLangCode("b+es+419"))
        assertFalse(LanguageManager.isValidLangCode("../evil"))
        assertFalse(LanguageManager.isValidLangCode("a/b"))
        assertFalse(LanguageManager.isValidLangCode("a\\b"))
        assertFalse(LanguageManager.isValidLangCode(".."))
        assertFalse(LanguageManager.isValidLangCode("x"))
        assertFalse(LanguageManager.isValidLangCode("a".repeat(25)))
    }
}
