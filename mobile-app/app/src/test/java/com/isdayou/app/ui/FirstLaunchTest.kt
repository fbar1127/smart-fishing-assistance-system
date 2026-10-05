package com.isdayou.app.ui

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The welcome screen shows on the first launch only: the flag starts off, is saved, and survives an app restart. */
class FirstLaunchTest {
    @get:Rule val folder = TemporaryFolder()

    /** Opens the store file the way the app does, runs [block], then closes it (like the app process ending). */
    private fun <T> withStore(file: File, block: suspend (DataStore<Preferences>) -> T): T = runBlocking {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        try { block(store) } finally { job.cancelAndJoin() }
    }

    @Test fun welcomeShowsOnFirstLaunch() {
        val file = File(folder.root, "first_launch.preferences_pb")
        assertTrue(withStore(file) { FirstLaunch.showWelcome(it).first() })
    }

    @Test fun getStartedHidesWelcome() {
        val file = File(folder.root, "first_launch.preferences_pb")
        withStore(file) { store ->
            FirstLaunch.markDone(store)
            assertFalse(FirstLaunch.showWelcome(store).first())
        }
    }

    @Test fun welcomeStaysHiddenAfterRestart() {
        val file = File(folder.root, "first_launch.preferences_pb")
        withStore(file) { FirstLaunch.markDone(it) }
        // A new store on the same file = the app started again.
        assertFalse(withStore(file) { FirstLaunch.showWelcome(it).first() })
    }

    @Test fun markingDoneTwiceIsHarmless() {
        val file = File(folder.root, "first_launch.preferences_pb")
        withStore(file) { FirstLaunch.markDone(it); FirstLaunch.markDone(it) }
        assertFalse(withStore(file) { FirstLaunch.showWelcome(it).first() })
    }
}
