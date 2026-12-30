package com.github.aminshojaei13.apksimrunner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Paths

class ApksimCliParserTest {

    @Test
    fun `parses real apksim skin list json output`() {
        val sampleJson = """
            [
              {
                "name": "galaxy-s25",
                "title": "Galaxy S25",
                "origin": "built-in",
                "device": "galaxy-s25",
                "kind": "phone",
                "deviceResolved": {"widthDp":384,"heightDp":832,"density":2.8125,"widthPx":1080,"heightPx":2340}
              },
              {
                "name": "pixel-10-pro-fold",
                "title": "Pixel 10 Pro Fold",
                "origin": "built-in",
                "device": "pixel-10-pro-fold",
                "kind": "foldable",
                "deviceResolved": {"widthDp":852,"heightDp":883,"density":2.4375,"widthPx":2076,"heightPx":2152}
              }
            ]
        """.trimIndent()

        val devices = ApksimCliClient.parseSkinsJson(sampleJson)
        assertEquals(2, devices.size)

        assertEquals("galaxy-s25", devices[0].id)
        assertEquals("Galaxy S25", devices[0].title)
        assertEquals("phone", devices[0].kind)
        assertEquals(ApksimDeviceSource.SKIN, devices[0].source)
        assertEquals("1080x2340", devices[0].resolutionLabel)
        assertEquals(listOf("--skin", "galaxy-s25"), devices[0].toLaunchArgs())

        assertEquals("pixel-10-pro-fold", devices[1].id)
        assertEquals("2076x2152", devices[1].resolutionLabel)
    }

    @Test
    fun `returns empty list for invalid or blank json`() {
        assertTrue(ApksimCliClient.parseSkinsJson("").isEmpty())
        assertTrue(ApksimCliClient.parseSkinsJson("not json").isEmpty())
        assertTrue(ApksimCliClient.parseSkinsJson("{}").isEmpty())
    }

    @Test
    fun `parses avd list output and skips empty notice`() {
        assertTrue(
            ApksimCliClient.parseAvdList("no apksim AVDs in /Users/dev/.android/avd (apksim avd install APP.apk)\n").isEmpty()
        )
        val parsed = ApksimCliClient.parseAvdList("apksim_phone  app-debug.apk  running\n\napksim_tablet  demo.apk  stopped\n")
        assertEquals(listOf("apksim_phone  app-debug.apk  running", "apksim_tablet  demo.apk  stopped"), parsed)
    }

    @Test
    fun `splits quoted extra arguments`() {
        val args = ApksimCliClient.splitCommandArgs("""--appearance dark --header "Authorization: Bearer abc" '--fresh'""")
        assertEquals(
            listOf("--appearance", "dark", "--header", "Authorization: Bearer abc", "--fresh"),
            args
        )
    }

    @Test
    fun `resolves window mode per platform`() {
        assertEquals("front", ApksimCliClient.resolveWindowMode("auto", HostOs.MAC))
        assertNull(ApksimCliClient.resolveWindowMode("auto", HostOs.LINUX))
        assertNull(ApksimCliClient.resolveWindowMode("auto", HostOs.WINDOWS))
        assertEquals("canvas", ApksimCliClient.resolveWindowMode("canvas", HostOs.MAC))
        assertNull(ApksimCliClient.resolveWindowMode("default", HostOs.MAC))
    }

    @Test
    fun `builds launch command with skin vs profile`() {
        val client = ApksimCliClient(
            resolver = ApksimExecutableResolver(os = HostOs.MAC),
            os = HostOs.MAC
        )
        val exe = Paths.get("/opt/homebrew/bin/apksim")
        val apk = Paths.get("/tmp/app-debug.apk")

        val skinCmd = client.buildLaunchCommand(
            executable = exe,
            device = ApksimDevice("galaxy-s25", "Galaxy S25", "phone", ApksimDeviceSource.SKIN),
            apkPath = apk,
            windowMode = "auto",
            extraArgs = "--appearance dark"
        )
        assertEquals(
            listOf("/opt/homebrew/bin/apksim", "--skin", "galaxy-s25", "--window", "front", "--appearance", "dark", apk.toAbsolutePath().normalize().toString()),
            skinCmd
        )

        val profileCmd = client.buildLaunchCommand(
            executable = exe,
            device = ApksimDevice("tablet", "Tablet", "tablet", ApksimDeviceSource.PROFILE),
            apkPath = apk,
            windowMode = "default",
            extraArgs = ""
        )
        assertEquals(
            listOf("/opt/homebrew/bin/apksim", "--device", "tablet", apk.toAbsolutePath().normalize().toString()),
            profileCmd
        )
    }
}
