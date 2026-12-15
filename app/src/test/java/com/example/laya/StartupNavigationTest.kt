package com.example.laya

import com.example.laya.ui.navigation.BottomTab
import org.junit.Assert.assertEquals
import org.junit.Test

class StartupNavigationTest {
    @Test
    fun resolvingHomeFirstLeavesEveryDestinationInitialized() {
        // Navigation resolves Home before the bottom bar requests the tab list.
        val homeRoute = BottomTab.Home.route
        assertEquals(
            listOf(homeRoute, "tab_search", "tab_online", "tab_library", "tab_insights"),
            BottomTab.destinations.map { it.route }
        )
    }
}
