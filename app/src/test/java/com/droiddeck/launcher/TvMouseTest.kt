package com.droiddeck.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class TvMouseTest {
    private val named = """
        Event Hub State:
          BuiltInKeyboardId: -2
          Devices:
            -1: Virtual
              Classes: KEYBOARD | VIRTUAL
              Path: <virtual>
              Location: 
            3: BJX 2.4G Receiver
              Classes: KEYBOARD | EXTERNAL
              Path: /dev/input/event8
              Location: usb-xhci-hcd.1.auto-1.2/input0
            4: BJX 2.4G Receiver Mouse
              Classes: CURSOR | EXTERNAL
              Path: /dev/input/event9
              Location: usb-xhci-hcd.1.auto-1.2/input1
            5: Telink Wireless Receiver Mouse
              Classes: KEYBOARD | CURSOR | EXTERNAL
              Location: usb-xhci-hcd.1.auto-1.4/input0
            6: goodix_ts
              Classes: TOUCH | TOUCH_MT
              Location: goodix_ts/input0
            7: uinput-pad
              Classes: CURSOR | VIRTUAL
              Location: 
        Input Reader State (Nums of device: 5):
          Device 5: Telink Wireless Receiver Mouse
            Sources: KEYBOARD | MOUSE
    """.trimIndent()

    @Test fun cursorDevicesWithAPortAreFound() {
        assertEquals(listOf("usb-xhci-hcd.1.auto-1.2/input1", "usb-xhci-hcd.1.auto-1.4/input0"), TvMouse.cursorPorts(named))
    }

    @Test fun classesGivenAsHexAreRead() {
        val hex = "  Devices:\n    2: Mouse\n      Classes: 0x80000008\n      Location: usb-a/input0\n    3: Keys\n      Classes: 0x80000003\n      Location: usb-b/input0\n"
        assertEquals(listOf("usb-a/input0"), TvMouse.cursorPorts(hex))
    }

    @Test fun aPortThatWouldNotSurviveAShellLineIsDropped() {
        val odd = "    2: Mouse\n      Classes: CURSOR\n      Location: usb'; reboot #\n"
        assertEquals(emptyList<String>(), TvMouse.cursorPorts(odd))
    }

    @Test fun nothingToReadMeansNoPorts() {
        assertEquals(emptyList<String>(), TvMouse.cursorPorts(""))
    }
}
