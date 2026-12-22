package com.jhc.detach

import org.junit.Assert.assertEquals
import org.junit.Test

class HookCheckTest {
    // booted at 1000, Play Store (pid 50) started 100 s later
    private val store = listOf("tck:100", "btime:1000", "proc:50:10000")
    private fun log(time: Int, pid: Int, text: String) = "log: $time.123  $pid  $pid D zygisk-detach: $text"
    private fun first(time: Int) = "first: $time.000  1  1 I init: hello"
    private fun status(state: String, pid: Int = 50, time: Int = 1103, error: String = "") =
        "status:pid=$pid;time=$time;packages=3;state=$state;error=$error;"

    private fun original(vararg lines: String) = HookCheck.parse(store + lines, ownModule = false)
    private fun own(vararg lines: String) = HookCheck.parse(store + lines, ownModule = true)

    @Test
    fun noStore() = assertEquals(HookState.StoreNotRunning, HookCheck.parse(listOf("tck:100"), true))

    @Test
    fun originalModuleSaysLoaded() =
        assertEquals(HookState.Working, original(log(1101, 50, "[122] Loaded com.android.vending")))

    @Test
    fun loadedIsNoProofWithOurModule() {
        val loaded = log(1101, 50, "Loaded com.android.vending")
        assertEquals(HookState.Unknown, own(loaded, first(1050)))
        assertEquals(HookState.Unknown, own(status("loaded"), first(1050)))
        assertEquals(HookState.Working, own(loaded, log(1103, 50, "Active in Play Store")))
    }

    @Test
    fun statusOutlivesTheLog() {
        assertEquals(HookState.Working, own(status("active"), first(9000)))
        assertEquals(HookState.Failed("no slot"), own(status("failed", error = "no slot"), first(9000)))
    }

    @Test
    fun statusOfAnEarlierProcessIsIgnored() {
        assertEquals(HookState.NotLoaded, own(status("active", pid = 49), first(1050)))
        // the same pid, but written before this process started
        assertEquals(HookState.NotLoaded, own(status("active", time = 1010), first(1005)))
    }

    @Test
    fun silence() {
        assertEquals(HookState.NotLoaded, original(first(1050)))
        // the log starts after Play Store did, so it can't tell
        assertEquals(HookState.Unknown, original(first(5000)))
    }

    @Test
    fun failure() = assertEquals(
        HookState.Failed("ERROR: pltHookCommit"), original(log(1101, 50, "[110] ERROR: pltHookCommit"))
    )
}
