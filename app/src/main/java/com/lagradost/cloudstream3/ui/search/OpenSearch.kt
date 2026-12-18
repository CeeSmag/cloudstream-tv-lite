package com.lagradost.cloudstream3.ui.search

import android.app.Activity
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigationrail.NavigationRailView
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R

/**
 * TV Lite has a single search screen. Places that used to open the separate quick-search page
 * (details "search" button, library items without a provider, home search bar) open the main
 * search tab with the text already filled in.
 */
object OpenSearch {
    fun withQuery(activity: Activity?, query: String?) {
        val act = activity ?: CommonActivity.activity ?: return
        MainActivity.nextSearchQuery = query
            ?.trim()
            ?.removeSuffix("(DUB)")
            ?.removeSuffix("(SUB)")
            ?.trim()
        act.findViewById<NavigationRailView>(R.id.nav_rail_view)?.selectedItemId =
            R.id.navigation_search
        act.findViewById<BottomNavigationView>(R.id.nav_view)?.selectedItemId =
            R.id.navigation_search
    }
}
