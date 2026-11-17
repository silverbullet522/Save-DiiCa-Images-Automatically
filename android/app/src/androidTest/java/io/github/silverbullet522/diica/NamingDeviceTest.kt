package io.github.silverbullet522.diica

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.download.CardParts
import io.github.silverbullet522.diica.download.backBases
import io.github.silverbullet522.diica.download.cardFileNames
import io.github.silverbullet522.diica.download.cardParts
import io.github.silverbullet522.diica.download.safeName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The naming rules again, on Android's ICU regex engine (which differs from the JVM's). */
@RunWith(AndroidJUnit4::class)
class NamingDeviceTest {
    @Test
    fun namingRulesWorkOnDevice() {
        assertEquals("_CON", safeName("CON"))
        assertEquals("Live_ 2026 _ Pack_", safeName("Live: 2026 / Pack?."))
        assertEquals("夏 Pack", safeName("夏　 Pack"))
        assertEquals(CardParts("伊達さゆり", "UR", "001"), cardParts("伊達さゆり UR001【Pack】"))
        assertEquals(CardParts("Liyuu", "SR", "００１"), cardParts("Liyuu SR００１"))
        assertNull(cardParts("【4_17(金)限定】『日本武道館』限定カード"))
        assertEquals(mapOf("a" to "SR001", "b" to "SR001 (2)"),
            cardFileNames(listOf(Item("a", "SR001", null), Item("b", "SR001", null))))
        assertEquals(mapOf("g" to "back-伊達さゆり SR"),
            backBases(mapOf("g" to listOf(Item("a", "伊達さゆり SR001【P】", null), Item("b", "伊達さゆり SR002【P】", null)))))
    }
}
