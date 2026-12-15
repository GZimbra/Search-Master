package io.github.gzimbra.searchmaster.feature.tabs

import io.github.gzimbra.searchmaster.engine.BrowserEngine
import io.github.gzimbra.searchmaster.engine.EngineHost
import io.github.gzimbra.searchmaster.engine.EngineSession
import io.github.gzimbra.searchmaster.engine.EngineSessionState
import io.github.gzimbra.searchmaster.engine.EngineViewRenderer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TabManagerTest {
    private val engine = FakeEngine()
    private val manager = TabManager(engine)

    @Test
    fun openSelectsAndLoads() {
        val tab = manager.open("https://example.com")
        assertEquals(tab.id, manager.state.value.selectedId)
        assertEquals(listOf("https://example.com"), engine.sessions.single().loaded)
    }

    @Test
    fun openInBackgroundKeepsSelection() {
        val first = manager.open("https://a.test")
        manager.open("https://b.test", select = false)
        assertEquals(first.id, manager.state.value.selectedId)
    }

    @Test
    fun closingSelectedSelectsNeighbourAndClosesSession() {
        val a = manager.open("https://a.test")
        val b = manager.open("https://b.test")
        manager.close(b.id)
        assertEquals(a.id, manager.state.value.selectedId)
        assertTrue(engine.sessions[1].closed)
    }

    @Test
    fun closingLastTabClearsSelection() {
        val a = manager.open("https://a.test")
        manager.close(a.id)
        assertNull(manager.state.value.selected)
    }

    @Test
    fun closePrivateTabsKeepsNormalOnes() {
        val normal = manager.open("https://a.test")
        manager.open("https://b.test", private = true)
        manager.open("https://c.test", private = true)
        manager.closePrivateTabs()
        assertEquals(listOf(normal.id), manager.state.value.tabs.map { it.id })
        assertEquals(normal.id, manager.state.value.selectedId)
    }

    @Test
    fun adoptInsertsNextToOpenerAndSelectsWithoutLoading() {
        val a = manager.open("https://a.test")
        val b = manager.open("https://b.test")
        val popup = FakeSession("popup", isPrivate = false)
        manager.adopt(popup, opener = a.session)
        assertEquals(listOf(a.id, "popup", b.id), manager.state.value.tabs.map { it.id })
        assertEquals("popup", manager.state.value.selectedId)
        assertTrue(popup.loaded.isEmpty())
    }

    @Test
    fun closingAdoptedTabReturnsToOpener() {
        val a = manager.open("https://a.test")
        manager.open("https://b.test")
        val popup = FakeSession("popup", isPrivate = false)
        manager.adopt(popup, opener = a.session)
        manager.close("popup")
        assertEquals(a.id, manager.state.value.selectedId)
    }

    private class FakeEngine : BrowserEngine {
        val sessions = mutableListOf<FakeSession>()

        override fun createSession(private: Boolean): EngineSession =
            FakeSession(sessions.size.toString(), private).also {
                sessions +=
                    it
            }

        override val viewRenderer = EngineViewRenderer { _, _ -> }

        override var host: EngineHost? = null
    }

    private class FakeSession(override val id: String, override val isPrivate: Boolean) : EngineSession {
        val loaded = mutableListOf<String>()
        var closed = false
        override val state: StateFlow<EngineSessionState> = MutableStateFlow(EngineSessionState())

        override fun loadUrl(url: String) {
            loaded += url
        }

        override fun goBack() = Unit

        override fun goForward() = Unit

        override fun reload() = Unit

        override fun stop() = Unit

        override fun close() {
            closed = true
        }
    }
}
